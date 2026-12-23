package app.isle.events

import android.app.Notification
import android.app.PendingIntent
import android.content.ComponentName
import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Icon
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.net.Uri
import android.os.SystemClock
import androidx.core.graphics.drawable.toBitmap
import androidx.core.net.toUri
import app.isle.core.ActivityCommand
import app.isle.core.ActivityContent
import app.isle.core.ActivityTier
import app.isle.core.LiveActivity
import app.isle.core.Playhead
import app.isle.events.MediaButtons.Role
import app.isle.overlay.content.Art
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import kotlin.math.abs

/** Follows the media players on the device and shows the one that is playing. */
internal class MediaMonitor(
    private val context: Context,
    private val scope: CoroutineScope,
    private val hub: ActivityHub,
    private val art: ArtStore,
    private val intents: PendingIntents,
) : ActivitySource, MediaSessionManager.OnActiveSessionsChangedListener {

    override val prefix = "media"

    private inner class Player(val controller: MediaController) : MediaController.Callback() {
        val id = "$prefix:${controller.packageName}"

        /** Turned out to discard what Isle asks for. See [press]. */
        var isDeaf = false

        override fun onPlaybackStateChanged(state: PlaybackState?) = choose()

        override fun onMetadataChanged(metadata: MediaMetadata?) {
            choose()
            if (shown === this) loadCover(this)
        }

        override fun onSessionDestroyed() {
            players.remove(controller.sessionToken)
            controller.unregisterCallback(this)
            choose()
        }
    }

    private val manager = context.getSystemService(MediaSessionManager::class.java)

    /** In the system's order, most relevant first. */
    private var players = LinkedHashMap<MediaSession.Token, Player>()
    private val notificationCovers = HashMap<String, Icon>()
    private val buttons = HashMap<String, Map<Role, PendingIntent?>>()
    private var checking: Job? = null
    private var shown: Player? = null
    private var retiring: Job? = null
    private var loading: Job? = null
    private var started = false

    fun start(listener: ComponentName) {
        try {
            manager.addOnActiveSessionsChangedListener(this, listener)
            started = true
            onActiveSessionsChanged(manager.getActiveSessions(listener))
        } catch (_: SecurityException) {
            // Notification access was withdrawn between being connected and getting here.
        }
    }

    fun stop() {
        if (!started) return
        started = false
        manager.removeOnActiveSessionsChangedListener(this)
        players.values.forEach { it.controller.unregisterCallback(it) }
        players.clear()
        notificationCovers.clear()
        buttons.clear()
        checking?.cancel()
        show(null)
    }

    override fun onActiveSessionsChanged(controllers: List<MediaController>?) {
        val previous = players
        players = LinkedHashMap()
        for (controller in controllers.orEmpty()) {
            if (controller.packageName == context.packageName) continue
            players[controller.sessionToken] = previous.remove(controller.sessionToken)
                ?: Player(controller).also(controller::registerCallback)
        }
        previous.values.forEach { it.controller.unregisterCallback(it) }
        choose()
    }

    fun onNotification(packageName: String, notification: Notification?) {
        val before = buttons[packageName]?.keys
        if (notification == null) {
            buttons.remove(packageName)
        } else {
            val actions = notification.actions.orEmpty()
            val compact = notification.extras.getIntArray(Notification.EXTRA_COMPACT_ACTIONS)?.toList().orEmpty()
            buttons[packageName] = MediaButtons.find(actions.map { it.title?.toString().orEmpty() }, compact)
                .mapValues { actions[it.value].actionIntent }
            notification.getLargeIcon()?.let { onPicture(packageName, it) }
        }
        if (buttons[packageName]?.keys != before && shown?.controller?.packageName == packageName) choose()
    }

    private fun onPicture(packageName: String, icon: Icon) {
        val isFirst = notificationCovers.put(packageName, icon) == null
        val current = shown ?: return
        if (current.controller.packageName == packageName && (isFirst || current.controller.metadata?.cover() == null)) {
            loadCover(current)
        }
    }

    // region Choosing

    private fun choose() {
        val current = shown?.takeIf { player -> players.values.any { it === player } }
        val next = current?.takeIf { it.isWorthShowing }
            ?: players.values.firstOrNull { it.isWorthShowing }
            ?: current
        show(next)
    }

    private fun show(next: Player?) {
        val before = shown
        shown = next
        val content = next?.content()
        if (before != null && (before.id != next?.id || content == null)) {
            hub.remove(before.id)
            art.remove(before.id)
        }
        if (next == null || content == null) {
            retiring?.cancel()
            retiring = null
            loading?.cancel()
            shown = null
            return
        }
        post(next, content)
        if (before !== next) loadCover(next)
        if (content.isPlaying) {
            retiring?.cancel()
            retiring = null
        } else if (retiring == null) {
            retire(next)
        }
    }

    /** Paused music stays around for a moment, in case it was only paused to say something. */
    private fun retire(player: Player) {
        retiring = scope.launch {
            delay(PAUSED_MS)
            hub.awaitClosed(player.id)
            retiring = null
            if (shown === player && !player.isPlaying) show(null)
        }
    }

    private fun post(player: Player, content: ActivityContent.Media) {
        val before = hub[player.id]?.content as? ActivityContent.Media
        if (before != null && before.copy(playhead = content.playhead) == content && before.playhead.isNear(content.playhead)) return
        hub.post(
            LiveActivity(
                id = player.id,
                tier = ActivityTier.MEDIA,
                content = content,
                appName = AppInfo.label(context, player.controller.packageName),
                packageName = player.controller.packageName,
                artKey = player.id,
                postedAt = SystemClock.elapsedRealtime(),
            ),
        )
    }

    /** Players report their position all the time. Only a jump is news. */
    private fun Playhead.isNear(other: Playhead): Boolean {
        val now = SystemClock.elapsedRealtime()
        return durationMs == other.durationMs && speed == other.speed &&
            abs(positionAt(now) - other.positionAt(now)) < DRIFT_MS
    }

    // endregion

    // region Reading a player

    private val Player.isPlaying: Boolean
        get() = when (controller.playbackState?.state) {
            PlaybackState.STATE_PLAYING, PlaybackState.STATE_BUFFERING, PlaybackState.STATE_CONNECTING,
            PlaybackState.STATE_FAST_FORWARDING, PlaybackState.STATE_REWINDING,
            PlaybackState.STATE_SKIPPING_TO_NEXT, PlaybackState.STATE_SKIPPING_TO_PREVIOUS,
            PlaybackState.STATE_SKIPPING_TO_QUEUE_ITEM,
            -> true
            else -> false
        }

    private val Player.isWorthShowing: Boolean get() = isPlaying && content() != null

    /** Null when the player has nothing to show for itself. */
    private fun Player.content(): ActivityContent.Media? {
        val state = controller.playbackState ?: return null
        val metadata = controller.metadata ?: return null
        val title = metadata.text(MediaMetadata.METADATA_KEY_TITLE, MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
        if (title.isBlank()) return null
        val duration = metadata.getLong(MediaMetadata.METADATA_KEY_DURATION).coerceAtLeast(0L)
        fun can(vararg actions: Long) = actions.any { state.actions and it != 0L }
        return ActivityContent.Media(
            title = title,
            artist = metadata.text(
                MediaMetadata.METADATA_KEY_ARTIST, MediaMetadata.METADATA_KEY_ALBUM_ARTIST,
                MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE, MediaMetadata.METADATA_KEY_AUTHOR,
            ),
            isPlaying = isPlaying,
            playhead = Playhead(
                positionMs = state.position.coerceAtLeast(0L),
                durationMs = duration,
                updatedAtElapsed = state.lastPositionUpdateTime.takeIf { it > 0L } ?: SystemClock.elapsedRealtime(),
                speed = if (state.state == PlaybackState.STATE_PLAYING) state.playbackSpeed else 0f,
            ),
            canSeek = duration > 0L && can(PlaybackState.ACTION_SEEK_TO) && !isDeaf,
            canSkipBack = has(Role.PREVIOUS) || can(PlaybackState.ACTION_SKIP_TO_PREVIOUS, PlaybackState.ACTION_REWIND),
            canSkipForward = has(Role.NEXT) || can(PlaybackState.ACTION_SKIP_TO_NEXT, PlaybackState.ACTION_FAST_FORWARD),
        )
    }

    private fun Player.button(role: Role): PendingIntent? = buttons[controller.packageName]?.get(role)

    private fun Player.has(role: Role) = button(role) != null

    private fun MediaMetadata.text(vararg keys: String): String =
        keys.firstNotNullOfOrNull { key -> getText(key)?.toString()?.trim()?.takeIf(String::isNotEmpty) }.orEmpty()

    private fun MediaMetadata.cover(): Bitmap? =
        getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?: getBitmap(MediaMetadata.METADATA_KEY_ART)
            ?: getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)

    // endregion

    // region Cover art

    /** The player's own cover, else one from this device, else the notification's, else the app icon. */
    private fun loadCover(player: Player) {
        loading?.cancel()
        loading = scope.launch {
            val metadata = player.controller.metadata
            val packageName = player.controller.packageName
            val cover = metadata?.cover()
                ?: metadata?.localCover()
                ?: notificationCovers[packageName]?.let { withContext(Dispatchers.Default) { it.draw() } }
                ?: run {
                    // Covers tend to arrive a little after the title. An icon in between would flash.
                    delay(COVER_PATIENCE_MS)
                    withContext(Dispatchers.Default) { AppInfo.icon(context, packageName, ICON_SIDE) }
                }
                ?: return@launch
            art.put(player.id, ArtStore.prepare(cover, Art.Style.TILE))
        }
    }

    private suspend fun MediaMetadata.localCover(): Bitmap? {
        val uri = listOf(
            MediaMetadata.METADATA_KEY_ALBUM_ART_URI, MediaMetadata.METADATA_KEY_ART_URI, MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI,
        ).firstNotNullOfOrNull { getString(it)?.toUri()?.takeIf(::isLocal) } ?: return null
        return withContext(Dispatchers.IO) {
            try {
                ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
                    decoder.setTargetSampleSize((maxOf(info.size.width, info.size.height) / COVER_SIDE).coerceAtLeast(1))
                }
            } catch (_: IOException) {
                null
            } catch (_: SecurityException) {
                null
            }
        }
    }

    /** Isle has no access to the internet, so covers that would have to be downloaded are out. */
    private fun isLocal(uri: Uri) =
        uri.scheme == ContentResolver.SCHEME_CONTENT || uri.scheme == ContentResolver.SCHEME_ANDROID_RESOURCE

    private fun Icon.draw(): Bitmap? = try {
        val drawable = loadDrawable(context)
        (drawable as? BitmapDrawable)?.bitmap ?: drawable?.toBitmap(COVER_SIDE, COVER_SIDE)
    } catch (_: RuntimeException) {
        null
    }

    // endregion

    override fun perform(activityId: String, command: ActivityCommand) {
        val player = shown?.takeIf { it.id == activityId } ?: return
        val controls = player.controller.transportControls
        val actions = player.controller.playbackState?.actions ?: 0L
        fun can(vararg wanted: Long) = wanted.any { actions and it != 0L }
        when (command) {
            ActivityCommand.Open ->
                if (!intents.send(player.controller.sessionActivity)) intents.launch(player.controller.packageName)
            ActivityCommand.PlayPause -> {
                val wasPlaying = player.isPlaying
                press(player, Role.PLAY_PAUSE, isSupported = true, worked = { player.isPlaying != wasPlaying }) {
                    if (wasPlaying) controls.pause() else controls.play()
                }
            }
            ActivityCommand.SkipNext -> press(
                player, Role.NEXT, can(PlaybackState.ACTION_SKIP_TO_NEXT, PlaybackState.ACTION_FAST_FORWARD), player.moved(),
            ) { if (can(PlaybackState.ACTION_SKIP_TO_NEXT)) controls.skipToNext() else controls.fastForward() }
            ActivityCommand.SkipPrevious -> press(
                player, Role.PREVIOUS, can(PlaybackState.ACTION_SKIP_TO_PREVIOUS, PlaybackState.ACTION_REWIND), player.moved(),
            ) { if (can(PlaybackState.ACTION_SKIP_TO_PREVIOUS)) controls.skipToPrevious() else controls.rewind() }
            is ActivityCommand.SeekTo -> controls.seekTo(command.positionMs)
            else -> Unit
        }
    }

    /**
     * Presses a button, whichever way the player listens to.
     *
     * The proper way is its session. But many players look up who is asking, and Android hides apps from
     * each other: they cannot find Isle and drop the command without a word. The buttons of their own
     * notification always work, so when nothing has happened after a moment, those are used, and from
     * then on right away.
     */
    private fun press(player: Player, role: Role, isSupported: Boolean, worked: () -> Boolean, ask: () -> Unit) {
        checking?.cancel()
        val button = player.button(role)
        if (button != null && (player.isDeaf || !isSupported) && intents.send(button)) return
        ask()
        if (button == null || !isSupported) return
        checking = scope.launch {
            delay(DEAF_MS)
            if (worked()) return@launch
            player.isDeaf = true
            intents.send(button)
            choose()
        }
    }

    /** Whether the player has gone somewhere else since. Right at the start of a track nobody can tell. */
    private fun Player.moved(): () -> Boolean {
        val before = content()
        return moved@{
            val now = content()
            if (before == null || now == null || before.title != now.title) return@moved true
            before.playhead.positionMs < DRIFT_MS || !before.playhead.isNear(now.playhead.copy(speed = before.playhead.speed))
        }
    }

    private companion object {
        /** Players on the device react within a fraction of this. */
        const val DEAF_MS = 600L
        const val PAUSED_MS = 10_000L
        const val DRIFT_MS = 1_200L
        const val COVER_PATIENCE_MS = 700L
        const val COVER_SIDE = 256
        const val ICON_SIDE = 192
    }
}
