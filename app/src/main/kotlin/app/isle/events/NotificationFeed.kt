package app.isle.events

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.service.notification.NotificationListenerService.Ranking
import android.service.notification.NotificationListenerService.RankingMap
import android.service.notification.StatusBarNotification
import app.isle.core.ActivityCommand
import app.isle.core.ActivityContent
import app.isle.core.ActivityContent.Message.Delivery
import app.isle.core.Lifetime
import app.isle.core.LiveActivity
import app.isle.core.LiveClock
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs

/**
 * Turns notifications into activities and presses their buttons.
 *
 * What it knows lives in memory, for as long as the notification does. Nothing is stored or logged.
 */
internal class NotificationFeed(
    private val context: Context,
    private val scope: CoroutineScope,
    private val hub: ActivityHub,
    art: ArtStore,
    private val clocks: ClockReader,
    private val intents: PendingIntents,
    /** Media notifications carry covers and buttons that a player's session may lack. Null when gone. */
    private val onMedia: (packageName: String, notification: Notification?) -> Unit,
) : ActivitySource {

    override val prefix = "ntf"

    private class Entry(val key: String, val packageName: String, val parsed: Parsed)

    private val parser = NotificationParser(context, clocks)
    private val pictures = PictureLoader(context, scope, art)
    private val entries = HashMap<String, Entry>()
    private val labels = HashMap<String, String>()

    /** Replies on their way, completed when the app reacts to them. */
    private val replies = HashMap<String, CompletableDeferred<Unit>>()

    /** The longest a countdown has been seen at, which stands in for its full length. */
    private val totals = HashMap<String, Long>()
    private var listener: NotificationListenerService? = null

    fun start(service: NotificationListenerService) {
        listener = service
        scope.launch {
            clocks.awaitStage()
            if (listener !== service) return@launch
            try {
                val ranking = service.currentRanking
                service.activeNotifications.orEmpty().forEach { accept(it, ranking, isNew = false) }
            } catch (_: SecurityException) {
                // Access was withdrawn in the meantime. The system is about to say so.
            }
        }
    }

    fun stop() {
        listener = null
        entries.keys.toList().forEach(::forget)
        labels.clear()
    }

    fun onPosted(sbn: StatusBarNotification, ranking: RankingMap) {
        if (listener != null) accept(sbn, ranking, isNew = true)
    }

    fun onRemoved(sbn: StatusBarNotification) {
        val id = idOf(sbn)
        if (parser.isMedia(sbn.notification)) onMedia(sbn.packageName, null)
        // A reply often makes the app clear its notification, which is as good as an answer.
        if (replies[id]?.complete(Unit) == true) entries.remove(id) else if (id in entries) forget(id)
    }

    private fun idOf(sbn: StatusBarNotification) = "$prefix:${sbn.key}"

    private fun accept(sbn: StatusBarNotification, ranking: RankingMap, isNew: Boolean) {
        if (sbn.packageName == context.packageName) return
        val rank = Ranking()
        if (!ranking.getRanking(sbn.key, rank)) return
        val notification = sbn.notification
        if (parser.isMedia(notification)) onMedia(sbn.packageName, notification)

        val id = idOf(sbn)
        val parsed = parser.parse(sbn, rank) ?: if (hub.replacesPopups()) parser.popup(sbn, rank) else null
        if (parsed == null) {
            if (id in entries) forget(id)
            return
        }
        val entry = Entry(sbn.key, sbn.packageName, parsed)
        val previous = entries.put(id, entry)

        if (parsed.content is ActivityContent.Message) {
            val reply = replies[id]
            if (reply != null) {
                reply.complete(Unit)
                return
            }
            val isRepeat = parsed.content.isGeneral && previous != null &&
                notification.flags and Notification.FLAG_ONLY_ALERT_ONCE != 0
            val isNews = isNew && !isRepeat && !parsed.isOwn && parsed.stamp != previous?.parsed?.stamp &&
                rank.importance >= NotificationManager.IMPORTANCE_DEFAULT && rank.matchesInterruptionFilter()
            val activity = activity(id, entry)
            if (isNews) hub.post(activity) else hub.refresh(activity)
            if (hub[id] == null) return
        } else {
            hub.post(activity(id, entry))
        }
        pictures.load(id, parsed.picture, sbn.packageName)
    }

    private fun activity(id: String, entry: Entry, content: ActivityContent = entry.parsed.content) = LiveActivity(
        id = id,
        tier = entry.parsed.tier,
        content = steady(id, content),
        appName = labels.getOrPut(entry.packageName) { AppInfo.label(context, entry.packageName) },
        packageName = entry.packageName,
        artKey = id,
        accent = entry.parsed.accent,
        lifetime = if (content is ActivityContent.Message) Lifetime.Brief(PeekTimes.MESSAGE) else Lifetime.Ongoing,
        urgent = entry.parsed.urgent,
        postedAt = SystemClock.elapsedRealtime(),
    )

    /** Keeps a clock where it was when an update moves it by less than anyone can see. */
    private fun steady(id: String, content: ActivityContent): ActivityContent {
        val before = hub[id]?.content
        return when (content) {
            is ActivityContent.Timer ->
                content.copy(clock = withTotal(id, content.clock.near((before as? ActivityContent.Timer)?.clock)))
            is ActivityContent.Call ->
                content.copy(clock = content.clock?.near((before as? ActivityContent.Call)?.clock))
            else -> content
        }
    }

    private fun LiveClock.near(before: LiveClock?): LiveClock {
        val isSame = before != null && isRunning && before.isRunning && countsDown == before.countsDown &&
            abs(anchorElapsed - before.anchorElapsed) < JITTER_MS
        return if (isSame) copy(anchorElapsed = checkNotNull(before).anchorElapsed) else this
    }

    private fun withTotal(id: String, clock: LiveClock): LiveClock {
        if (!clock.countsDown) return clock
        val total = maxOf(totals[id] ?: 0L, clock.valueAt(SystemClock.elapsedRealtime()))
        totals[id] = total
        return clock.copy(totalMs = total.takeIf { it > 0L })
    }

    private fun forget(id: String) {
        entries.remove(id)
        totals.remove(id)
        pictures.forget(id)
        hub.remove(id)
    }

    // region Commands

    override fun perform(activityId: String, command: ActivityCommand) {
        val entry = entries[activityId] ?: return
        val handles = entry.parsed.handles
        when (command) {
            ActivityCommand.Open -> {
                val opened = intents.send(handles.open) || intents.launch(entry.packageName)
                if (opened && handles.closesWhenOpened) cancel(entry)
            }
            ActivityCommand.Answer -> intents.send(handles.answer)
            ActivityCommand.Decline -> intents.send(handles.decline)
            ActivityCommand.HangUp -> intents.send(handles.hangUp)
            is ActivityCommand.Press -> {
                intents.send(handles.buttons.getOrNull(command.index))
                // "Mark as read" and its like leave nothing to look at.
                if (entry.parsed.content is ActivityContent.Message) hub.finish(activityId)
            }
            is ActivityCommand.Reply -> reply(activityId, entry, command.text)
            ActivityCommand.Clear -> {
                hub.finish(activityId)
                cancel(entry)
            }
            ActivityCommand.PlayPause, ActivityCommand.SkipNext, ActivityCommand.SkipPrevious,
            is ActivityCommand.SeekTo,
            -> Unit
        }
    }

    private fun cancel(entry: Entry) {
        listener?.cancelNotification(entry.key)
    }

    private fun reply(id: String, entry: Entry, text: String) {
        val message = entry.parsed.content as? ActivityContent.Message ?: return
        val action = entry.parsed.handles.reply ?: return
        fun show(delivery: Delivery) = hub.refresh(activity(id, entry, message.copy(delivery = delivery)))

        val answered = CompletableDeferred<Unit>()
        replies[id] = answered
        if (!intents.reply(action, text)) {
            replies.remove(id)
            show(Delivery.FAILED)
            return
        }
        show(Delivery.SENDING)
        scope.launch {
            // Apps confirm by updating or clearing the notification. A few never do.
            withTimeoutOrNull(REPLY_PATIENCE_MS) { answered.await() }
            replies.remove(id)
            show(Delivery.SENT)
            delay(SENT_MS)
            hub.finish(id)
            if (id !in entries) forget(id)
        }
    }

    // endregion

    private companion object {
        const val JITTER_MS = 60L
        const val REPLY_PATIENCE_MS = 3_000L
        const val SENT_MS = 1_100L
    }
}
