package app.isle.events

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import android.os.SystemClock
import androidx.annotation.ColorInt
import androidx.annotation.DrawableRes
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.content.ContextCompat
import androidx.core.graphics.createBitmap
import app.isle.R
import app.isle.core.ActionLabel
import app.isle.core.ActivityCommand
import app.isle.core.ActivityContent
import app.isle.core.ActivityContent.Message.Delivery
import app.isle.core.ActivityTier
import app.isle.core.Lifetime
import app.isle.core.LiveActivity
import app.isle.core.LiveClock
import app.isle.core.Playhead
import app.isle.core.SystemAlert
import app.isle.overlay.content.Art
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Acts out every kind of activity with made-up content. The buttons work, so all of the island can
 * be tried without a phone call, a delivery or a walk.
 */
class DemoDirector(
    context: Context,
    private val hub: ActivityHub,
    private val art: ArtStore,
    private val scope: CoroutineScope,
) : ActivitySource {

    enum class Scene(val tier: ActivityTier) {
        MEDIA(ActivityTier.MEDIA),
        CALL(ActivityTier.CALL),
        TIMER(ActivityTier.TIMER),
        NAVIGATION(ActivityTier.NAVIGATION),
        DELIVERY(ActivityTier.NOTIFICATION),
        MESSAGE(ActivityTier.NOTIFICATION),
        CHARGING(ActivityTier.SYSTEM),
        LOW_BATTERY(ActivityTier.SYSTEM),
        BLUETOOTH(ActivityTier.SYSTEM),
        RINGER(ActivityTier.SYSTEM),
        FLASHLIGHT(ActivityTier.SYSTEM),
        ;

        val id: String get() = "$PREFIX:${name.lowercase()}"
    }

    override val prefix = PREFIX

    private val app = context.applicationContext
    private val acts = HashMap<Scene, Job>()
    private var tour: Job? = null

    private val mutablePlaying = MutableStateFlow<Set<Scene>>(emptySet())

    /** Scenes that are on right now. */
    val playing: StateFlow<Set<Scene>> = mutablePlaying.asStateFlow()

    private val mutableTouring = MutableStateFlow(false)
    val touring: StateFlow<Boolean> = mutableTouring.asStateFlow()

    fun toggle(scene: Scene) = if (scene in playing.value) stop(scene) else play(scene)

    fun play(scene: Scene) {
        acts.remove(scene)?.cancel()
        // A fresh start, so that a scene swiped away earlier comes back.
        hub.remove(scene.id)
        mutablePlaying.update { it + scene }
        acts[scene] = scope.launch {
            when (scene) {
                Scene.MEDIA -> playMedia()
                Scene.CALL -> playCall()
                Scene.TIMER -> playTimer(TIMER_MS)
                Scene.NAVIGATION -> playNavigation()
                Scene.DELIVERY -> playDelivery()
                Scene.MESSAGE -> playMessage()
                Scene.CHARGING -> alert(scene, SystemAlert.Charging(level = 64, minutesToFull = 38))
                Scene.LOW_BATTERY -> alert(scene, SystemAlert.LowBattery(level = 15))
                Scene.BLUETOOTH -> alert(scene, SystemAlert.Bluetooth(app.getString(R.string.demo_headphones), connected = true))
                Scene.RINGER -> alert(scene, SystemAlert.Ringer(SystemAlert.Ringer.Mode.VIBRATE))
                Scene.FLASHLIGHT -> alert(scene, SystemAlert.Flashlight)
            }
        }
    }

    fun stop(scene: Scene) {
        acts.remove(scene)?.cancel()
        mutablePlaying.update { it - scene }
        hub.remove(scene.id)
        art.remove(scene.id)
    }

    fun stopAll() {
        tour?.cancel()
        tour = null
        mutableTouring.value = false
        playing.value.forEach(::stop)
    }

    /** Everything once, in an order that shows how activities make way for each other. */
    fun startTour() {
        stopAll()
        mutableTouring.value = true
        tour = scope.launch {
            play(Scene.MEDIA)
            delay(3_500)
            play(Scene.MESSAGE)
            delay(PeekTimes.MESSAGE + 1_000)
            play(Scene.TIMER)
            delay(3_000)
            play(Scene.CALL)
            delay(3_500)
            answer()
            delay(4_000)
            stop(Scene.CALL)
            delay(1_200)
            play(Scene.NAVIGATION)
            delay(4_500)
            stop(Scene.NAVIGATION)
            stop(Scene.TIMER)
            delay(800)
            play(Scene.DELIVERY)
            delay(4_000)
            for (scene in listOf(Scene.CHARGING, Scene.BLUETOOTH, Scene.RINGER, Scene.FLASHLIGHT, Scene.LOW_BATTERY)) {
                play(scene)
                delay(PeekTimes.SYSTEM + 900)
            }
            delay(1_000)
            playing.value.forEach(::stop)
            mutableTouring.value = false
        }
    }

    override fun perform(activityId: String, command: ActivityCommand) {
        val scene = Scene.entries.firstOrNull { it.id == activityId } ?: return
        when (scene) {
            Scene.MEDIA -> commandMedia(command)
            Scene.CALL -> when (command) {
                ActivityCommand.Answer -> answer()
                ActivityCommand.Decline, ActivityCommand.HangUp -> stop(Scene.CALL)
                else -> Unit
            }
            Scene.TIMER -> if (command is ActivityCommand.Press) commandTimer(command.index)
            Scene.NAVIGATION -> if (command is ActivityCommand.Press) stop(scene)
            Scene.MESSAGE -> commandMessage(command)
            Scene.FLASHLIGHT, Scene.LOW_BATTERY, Scene.BLUETOOTH, Scene.CHARGING, Scene.RINGER, Scene.DELIVERY ->
                if (command is ActivityCommand.Press || command is ActivityCommand.Clear) stop(scene)
        }
    }

    // region Media

    private class Track(val title: Int, val artist: Int, val lengthMs: Long, val from: Int, val to: Int)

    private val tracks = listOf(
        Track(R.string.demo_track_1, R.string.demo_artist_1, 214_000, 0xFFFF7A59.toInt(), 0xFF7A2CF5.toInt()),
        Track(R.string.demo_track_2, R.string.demo_artist_2, 187_000, 0xFF27D3A2.toInt(), 0xFF1556C0.toInt()),
        Track(R.string.demo_track_3, R.string.demo_artist_3, 251_000, 0xFFFFD24A.toInt(), 0xFFEB3C7B.toInt()),
    )
    private var trackIndex = 0

    private suspend fun playMedia() {
        trackIndex = 0
        postTrack(positionMs = 42_000, playing = true)
        while (true) {
            val media = media() ?: return
            val left = media.playhead.run { durationMs - positionAt(now()) }
            delay(left.coerceAtLeast(500))
            if (media()?.isPlaying == true && media()?.playhead?.fractionAt(now()) == 1f) skip(1)
        }
    }

    private fun media() = hub[Scene.MEDIA.id]?.content as? ActivityContent.Media

    private fun postTrack(positionMs: Long, playing: Boolean) {
        val track = tracks[trackIndex]
        art.put(Scene.MEDIA.id, cover(track.from, track.to, trackIndex))
        post(
            Scene.MEDIA,
            ActivityContent.Media(
                title = app.getString(track.title),
                artist = app.getString(track.artist),
                isPlaying = playing,
                playhead = Playhead(positionMs, track.lengthMs, now(), if (playing) 1f else 0f),
                canSeek = true,
                canSkipBack = true,
                canSkipForward = true,
            ),
        )
    }

    private fun skip(step: Int) {
        trackIndex = Math.floorMod(trackIndex + step, tracks.size)
        postTrack(positionMs = 0, playing = media()?.isPlaying ?: true)
    }

    private fun commandMedia(command: ActivityCommand) {
        val media = media() ?: return
        when (command) {
            ActivityCommand.PlayPause -> postTrack(media.playhead.positionAt(now()), !media.isPlaying)
            ActivityCommand.SkipNext -> skip(1)
            ActivityCommand.SkipPrevious -> skip(-1)
            is ActivityCommand.SeekTo -> postTrack(command.positionMs, media.isPlaying)
            else -> Unit
        }
    }

    // endregion

    // region Call

    private fun playCall() {
        art.put(Scene.CALL.id, portrait(app.getString(R.string.demo_caller), 0xFF4F8CFF.toInt(), 0xFF9B5CFF.toInt()))
        post(
            Scene.CALL,
            ActivityContent.Call(
                caller = app.getString(R.string.demo_caller),
                detail = app.getString(R.string.call_incoming),
                phase = ActivityContent.Call.Phase.RINGING,
                canAnswer = true,
                canDecline = true,
            ),
            urgent = true,
        )
    }

    private fun answer() {
        if (hub[Scene.CALL.id] == null) return
        post(
            Scene.CALL,
            ActivityContent.Call(
                caller = app.getString(R.string.demo_caller),
                phase = ActivityContent.Call.Phase.ONGOING,
                clock = LiveClock(now(), countsDown = false),
                canHangUp = true,
            ),
        )
    }

    // endregion

    // region Timer

    private var timer = LiveClock(0, countsDown = true)

    private suspend fun playTimer(totalMs: Long) {
        timer = LiveClock(now() + totalMs, countsDown = true, totalMs = totalMs)
        runTimer()
    }

    private suspend fun runTimer() {
        postTimer(finished = false)
        if (!timer.isRunning) return
        delay(timer.valueAt(now()))
        postTimer(finished = true)
    }

    private fun postTimer(finished: Boolean) = post(
        Scene.TIMER,
        ActivityContent.Timer(
            label = app.getString(R.string.demo_timer),
            clock = timer,
            isFinished = finished,
            actions = listOf(
                ActionLabel(
                    0,
                    app.getString(
                        when {
                            finished -> R.string.demo_stop
                            timer.isRunning -> R.string.media_pause
                            else -> R.string.demo_resume
                        },
                    ),
                ),
                ActionLabel(1, app.getString(R.string.demo_add_minute)),
            ),
        ),
        urgent = finished,
    )

    private fun commandTimer(index: Int) {
        val left = timer.valueAt(now())
        val total = timer.totalMs ?: TIMER_MS
        timer = when {
            index == 1 && timer.isRunning -> LiveClock(now() + left + 60_000, true, totalMs = maxOf(total, left + 60_000))
            index == 1 -> timer.copy(frozenMs = left + 60_000, totalMs = maxOf(total, left + 60_000))
            left == 0L -> return stop(Scene.TIMER)
            timer.isRunning -> timer.copy(frozenMs = left)
            else -> LiveClock(now() + left, true, totalMs = total)
        }
        acts.remove(Scene.TIMER)?.cancel()
        acts[Scene.TIMER] = scope.launch { runTimer() }
    }

    // endregion

    // region Navigation and delivery

    private suspend fun playNavigation() {
        val steps = listOf(
            Triple(R.drawable.ic_turn_right, R.string.demo_step_1, 240),
            Triple(R.drawable.ic_straight, R.string.demo_step_2, 600),
            Triple(R.drawable.ic_turn_left, R.string.demo_step_3, 180),
        )
        while (true) {
            for ((icon, instruction, metres) in steps) {
                art.put(Scene.NAVIGATION.id, glyph(icon))
                for (left in metres downTo 20 step 20) {
                    post(
                        Scene.NAVIGATION,
                        ActivityContent.Navigation(
                            distance = app.getString(R.string.demo_metres, left),
                            instruction = app.getString(instruction),
                            eta = app.getString(R.string.demo_eta),
                            actions = listOf(ActionLabel(0, app.getString(R.string.demo_end_route))),
                        ),
                    )
                    delay(1_100)
                }
            }
        }
    }

    private suspend fun playDelivery() {
        for (minutes in 14 downTo 0) {
            post(
                Scene.DELIVERY,
                ActivityContent.Progress(
                    title = app.getString(if (minutes > 0) R.string.demo_delivery else R.string.demo_delivered),
                    detail = app.getString(R.string.demo_delivery_detail),
                    fraction = 1f - minutes / 16f,
                    status = if (minutes > 0) app.getString(R.string.demo_minutes, minutes) else null,
                    segments = listOf(2f, 3f, 4f),
                ),
                accent = 0xFFFFB13B.toInt(),
            )
            delay(3_000)
        }
        stop(Scene.DELIVERY)
    }

    // endregion

    // region Message and alerts

    private suspend fun playMessage() {
        val sender = app.getString(R.string.demo_sender)
        art.put(Scene.MESSAGE.id, portrait(sender, 0xFFFFA63D.toInt(), 0xFFE0457B.toInt()))
        postMessage(Delivery.NONE)
        delay(PeekTimes.MESSAGE + 500)
        // The card may have been opened meanwhile, and then the message is still needed.
        mutablePlaying.update { it - Scene.MESSAGE }
    }

    private fun postMessage(delivery: Delivery) = post(
        Scene.MESSAGE,
        ActivityContent.Message(
            sender = app.getString(R.string.demo_sender),
            text = app.getString(R.string.demo_message),
            canReply = true,
            delivery = delivery,
        ),
        lifetime = Lifetime.Brief(PeekTimes.MESSAGE),
    )

    private fun commandMessage(command: ActivityCommand) {
        when (command) {
            is ActivityCommand.Reply -> {
                acts.remove(Scene.MESSAGE)?.cancel()
                acts[Scene.MESSAGE] = scope.launch {
                    postMessage(Delivery.SENDING)
                    delay(900)
                    postMessage(Delivery.SENT)
                    delay(1_300)
                    hub.finish(Scene.MESSAGE.id)
                    stop(Scene.MESSAGE)
                }
            }
            ActivityCommand.Clear -> stop(Scene.MESSAGE)
            else -> Unit
        }
    }

    private suspend fun alert(scene: Scene, alert: SystemAlert) {
        post(scene, ActivityContent.System(alert), lifetime = Lifetime.Brief(PeekTimes.SYSTEM))
        delay(PeekTimes.SYSTEM + 500)
        mutablePlaying.update { it - scene }
    }

    // endregion

    private fun post(
        scene: Scene,
        content: ActivityContent,
        urgent: Boolean = false,
        lifetime: Lifetime = Lifetime.Ongoing,
        accent: Int? = null,
    ) = hub.post(
        LiveActivity(
            id = scene.id,
            tier = scene.tier,
            content = content,
            appName = app.getString(R.string.app_name),
            artKey = scene.id,
            accent = accent,
            lifetime = lifetime,
            urgent = urgent,
            postedAt = now(),
        ),
    )

    // region Pictures

    private fun cover(@ColorInt from: Int, @ColorInt to: Int, variant: Int): Art {
        val bitmap = createBitmap(SIDE, SIDE)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.shader = LinearGradient(0f, 0f, SIDE.toFloat(), SIDE.toFloat(), from, to, Shader.TileMode.CLAMP)
        canvas.drawPaint(paint)
        paint.shader = null
        paint.color = 0x38FFFFFF
        when (variant) {
            0 -> repeat(3) { canvas.drawCircle(SIDE * 0.68f, SIDE * 0.34f, SIDE * (0.14f + 0.13f * it), paint) }
            1 -> repeat(5) { canvas.drawRect(0f, SIDE * (0.5f + 0.1f * it), SIDE.toFloat(), SIDE * (0.54f + 0.1f * it), paint) }
            else -> {
                canvas.drawCircle(SIDE * 0.5f, SIDE * 0.62f, SIDE * 0.26f, paint)
                canvas.drawRect(0f, SIDE * 0.62f, SIDE.toFloat(), SIDE * 0.66f, paint)
            }
        }
        return Art(bitmap.asImageBitmap(), ArtStore.readableOnBlack(from))
    }

    private fun portrait(name: String, @ColorInt from: Int, @ColorInt to: Int): Art {
        val bitmap = createBitmap(SIDE, SIDE)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.shader = LinearGradient(0f, 0f, 0f, SIDE.toFloat(), from, to, Shader.TileMode.CLAMP)
        canvas.drawPaint(paint)
        paint.shader = null
        paint.color = 0xFFFFFFFF.toInt()
        paint.textAlign = Paint.Align.CENTER
        paint.textSize = SIDE * 0.46f
        paint.typeface = Typeface.DEFAULT_BOLD
        canvas.drawText(name.take(1), SIDE / 2f, SIDE / 2f - (paint.ascent() + paint.descent()) / 2f, paint)
        return Art(bitmap.asImageBitmap(), ArtStore.readableOnBlack(from), Art.Style.ROUND)
    }

    private fun glyph(@DrawableRes icon: Int): Art {
        val bitmap: Bitmap = createBitmap(SIDE, SIDE)
        val drawable = checkNotNull(ContextCompat.getDrawable(app, icon)).mutate()
        drawable.setTint(0xFFFFFFFF.toInt())
        drawable.setBounds(0, 0, SIDE, SIDE)
        drawable.draw(Canvas(bitmap))
        return Art(bitmap.asImageBitmap())
    }

    // endregion

    private fun now() = SystemClock.elapsedRealtime()

    companion object {
        const val PREFIX = "demo"
        private const val SIDE = 192
        private const val TIMER_MS = 75_000L
    }
}
