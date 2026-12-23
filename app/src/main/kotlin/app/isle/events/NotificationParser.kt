package app.isle.events

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.res.Resources
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.service.notification.NotificationListenerService.Ranking
import android.service.notification.StatusBarNotification
import android.telecom.TelecomManager
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import androidx.annotation.RequiresApi
import androidx.core.app.NotificationCompat
import androidx.core.app.Person
import androidx.core.os.BundleCompat
import app.isle.R
import app.isle.core.ActionLabel
import app.isle.core.ActivityContent
import app.isle.core.ActivityTier
import app.isle.core.LiveClock
import app.isle.overlay.content.Art

/** What a notification turned out to be, and what is needed to act on it. */
internal class Parsed(
    val content: ActivityContent,
    val tier: ActivityTier,
    val handles: Handles,
    /** Null when Isle's own symbol says it better. */
    val picture: Picture? = null,
    val accent: Int? = null,
    val urgent: Boolean = false,
    /** Tells one message from the next. Null for everything else. */
    val stamp: Int? = null,
    /** The latest message was written by the person holding the phone. */
    val isOwn: Boolean = false,
)

/** Other apps' buttons. They stay inside this package. */
internal class Handles(
    val open: PendingIntent?,
    val closesWhenOpened: Boolean = false,
    /** In the order of the notification's own list, so that [ActionLabel.index] fits. */
    val buttons: List<PendingIntent?> = emptyList(),
    val answer: PendingIntent? = null,
    val decline: PendingIntent? = null,
    val hangUp: PendingIntent? = null,
    val reply: Notification.Action? = null,
)

internal class Picture(val icon: Icon?, val style: Art.Style)

/**
 * Works out which notifications the island can show, and as what. Prefers what apps declare, such as
 * the call, progress and metric styles, and falls back to categories and wording.
 *
 * Nothing in here is ever logged or stored.
 */
@SuppressLint("InlinedApi") // Names of extras and categories. On older versions nobody sends them.
internal class NotificationParser(private val context: Context, private val clocks: ClockReader) {

    private val telecom = context.getSystemService(TelecomManager::class.java)

    // Looked up each time, because the phone's language can change while Isle runs.

    /** What Android 15 and later put in place of a text with a one-time code in it. */
    private val hiddenText: String? get() = systemText("redacted_notification_message")

    private val callWords: Map<CallButtons.Role, String>
        get() = buildMap {
            systemText("call_notification_answer_action")?.let { put(CallButtons.Role.ANSWER, it) }
            systemText("call_notification_decline_action")?.let { put(CallButtons.Role.DECLINE, it) }
            systemText("call_notification_hang_up_action")?.let { put(CallButtons.Role.HANG_UP, it) }
        }

    fun parse(sbn: StatusBarNotification, ranking: Ranking): Parsed? {
        val notification = sbn.notification
        if (notification.has(Notification.FLAG_GROUP_SUMMARY)) return null
        if (ranking.isSuspended || ranking.importance <= NotificationManager.IMPORTANCE_MIN) return null
        if (isMedia(notification)) return null
        return call(sbn, ranking)
            ?: navigation(sbn)
            ?: timer(sbn)
            ?: progress(notification)
            ?: message(sbn)
    }

    /** The player itself is asked through its media session, which knows much more. */
    fun isMedia(notification: Notification): Boolean =
        notification.extras.containsKey(Notification.EXTRA_MEDIA_SESSION) ||
            notification.category == Notification.CATEGORY_TRANSPORT

    // region Calls

    private fun call(sbn: StatusBarNotification, ranking: Ranking): Parsed? {
        val notification = sbn.notification
        val extras = notification.extras
        val isStyled = extras.getString(Notification.EXTRA_TEMPLATE) == CALL_STYLE
        val isDeclared = isStyled || notification.category == Notification.CATEGORY_CALL
        if (!isStyled) {
            // Some phone apps only mark the incoming call. Nobody else is trusted without a mark: a
            // VPN has a button to disconnect, too.
            if (!isDeclared && sbn.packageName != telecom?.defaultDialerPackage) return null
            // What is left of a missed call.
            if (!notification.isLasting && notification.fullScreenIntent == null) return null
        }

        val hasClock = extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER)
        val type = extras.getInt(Notification.EXTRA_CALL_TYPE)
        val mayRing = when (type) {
            CALL_TYPE_INCOMING, CALL_TYPE_SCREENING -> true
            CALL_TYPE_ONGOING -> false
            else -> !hasClock
        }
        val buttons = HashMap<CallButtons.Role, PendingIntent?>()
        if (!isStyled) {
            val translated = callWords
            for (action in notification.actions.orEmpty()) {
                val role = CallButtons.roleOf(action.title?.toString().orEmpty(), translated, action.title.paint(), mayRing)
                if (role != null) buttons.putIfAbsent(role, action.actionIntent)
            }
        }
        val answer = extras.intent(Notification.EXTRA_ANSWER_INTENT) ?: buttons[CallButtons.Role.ANSWER]
        val hangUp = extras.intent(Notification.EXTRA_HANG_UP_INTENT) ?: buttons[CallButtons.Role.HANG_UP]
        val isRinging = mayRing && (type != 0 || answer != null || notification.fullScreenIntent != null)
        // Screening has a "hang up" button where an incoming call has "decline".
        val decline = extras.intent(Notification.EXTRA_DECLINE_INTENT) ?: buttons[CallButtons.Role.DECLINE]
            ?: hangUp.takeIf { isRinging }
        if (!isDeclared && hangUp == null) return null

        // Do Not Disturb keeps this caller from ringing.
        if (isRinging && !ranking.matchesInterruptionFilter()) return null

        val person = BundleCompat.getParcelable(extras, Notification.EXTRA_CALL_PERSON, android.app.Person::class.java)
        val now = SystemClock.elapsedRealtime()
        return Parsed(
            content = ActivityContent.Call(
                caller = person?.name.clean() ?: extras.text(Notification.EXTRA_TITLE) ?: context.getString(R.string.call_unknown),
                detail = extras.text(Notification.EXTRA_VERIFICATION_TEXT) ?: extras.text(Notification.EXTRA_TEXT),
                phase = if (isRinging) ActivityContent.Call.Phase.RINGING else ActivityContent.Call.Phase.ONGOING,
                clock = if (hasClock && !isRinging) Clocks.running(notification.whenElapsed(now), countsDown = false) else null,
                canAnswer = isRinging && answer != null,
                canDecline = isRinging && decline != null,
                canHangUp = !isRinging && hangUp != null,
                isVideo = extras.getBoolean(Notification.EXTRA_CALL_IS_VIDEO),
            ),
            tier = ActivityTier.CALL,
            handles = Handles(
                open = notification.contentIntent ?: notification.fullScreenIntent,
                answer = answer,
                decline = decline,
                hangUp = hangUp,
            ),
            picture = (person?.icon ?: notification.getLargeIcon())?.let { Picture(it, Art.Style.ROUND) },
            urgent = isRinging,
        )
    }

    /** Colour of the first letter, if the app painted its button. */
    private fun CharSequence?.paint(): Int? =
        (this as? Spanned)?.getSpans(0, length, ForegroundColorSpan::class.java)?.firstOrNull()?.foregroundColor

    // endregion

    // region Navigation

    private fun navigation(sbn: StatusBarNotification): Parsed? {
        val notification = sbn.notification
        if (!notification.isLasting) return null
        val isDeclared = notification.category == Notification.CATEGORY_NAVIGATION
        if (!isDeclared && sbn.packageName !in NavigationApps) return null
        val extras = notification.extras
        val reading = NavigationText.read(
            title = extras.text(Notification.EXTRA_TITLE).orEmpty(),
            text = extras.text(Notification.EXTRA_TEXT) ?: extras.text(Notification.EXTRA_BIG_TEXT).orEmpty(),
            subText = extras.text(Notification.EXTRA_SUB_TEXT).orEmpty(),
            isNavigation = isDeclared,
        ) ?: return null
        return Parsed(
            content = ActivityContent.Navigation(
                distance = reading.distance.ifEmpty { notification.critical().orEmpty() },
                instruction = reading.instruction,
                eta = reading.eta,
                actions = labels(notification),
            ),
            tier = ActivityTier.NAVIGATION,
            handles = handles(notification),
            picture = notification.getLargeIcon()?.let { Picture(it, Art.Style.TILE) },
            accent = accent(notification),
        )
    }

    // endregion

    // region Timers

    private class Clock(val clock: LiveClock, val label: String?, val isFinished: Boolean)

    private fun timer(sbn: StatusBarNotification): Parsed? {
        val notification = sbn.notification
        // Newer clock apps let people swipe their timers away and so no longer call them ongoing.
        if (!notification.isLasting && !sbn.isFromClock) return null
        val now = SystemClock.elapsedRealtime()
        val found = metricClock(notification, now) ?: plainClock(notification, now) ?: customClock(sbn, now) ?: return null
        return Parsed(
            content = ActivityContent.Timer(
                label = notification.extras.text(Notification.EXTRA_TITLE) ?: found.label ?: appName(sbn.packageName),
                clock = found.clock,
                isFinished = found.isFinished,
                actions = labels(notification),
            ),
            tier = ActivityTier.TIMER,
            handles = handles(notification),
            accent = accent(notification),
            urgent = found.isFinished,
        )
    }

    /** Android 17's own way to show timers and stopwatches. */
    private fun metricClock(notification: Notification, now: Long): Clock? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.CINNAMON_BUN) return null
        val style = styleOf(notification) as? Notification.MetricStyle ?: return null
        val metric = (listOfNotNull(style.criticalMetric) + style.metrics)
            .firstOrNull { it.value is Notification.Metric.TimeDifference } ?: return null
        val value = metric.value as Notification.Metric.TimeDifference
        val countsDown = value.isTimer
        val paused = value.pausedDuration
        val zero = value.zeroElapsedRealtime
            ?: value.zeroTime?.let { now + (it.toEpochMilli() - System.currentTimeMillis()) }
        return when {
            paused != null -> Clock(Clocks.frozen(paused.toMillis(), countsDown), metric.label.clean(), isFinished = false)
            zero != null -> Clock(Clocks.running(zero, countsDown), metric.label.clean(), countsDown && zero <= now)
            else -> null
        }
    }

    /** The clock every notification can show in place of its time. */
    private fun plainClock(notification: Notification, now: Long): Clock? {
        val extras = notification.extras
        if (!extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER) || notification.`when` <= 0L) return null
        if (hasProgress(extras)) return null
        val countsDown = extras.getBoolean(Notification.EXTRA_CHRONOMETER_COUNT_DOWN)
        // Lots of apps count up for as long as they run, a VPN for example. That is not a stopwatch.
        if (!countsDown && notification.category !in ClockCategories) return null
        val zero = notification.whenElapsed(now)
        return Clock(Clocks.running(zero, countsDown), label = null, isFinished = countsDown && zero <= now)
    }

    private fun customClock(sbn: StatusBarNotification, now: Long): Clock? {
        val notification = sbn.notification
        // Building a layout takes a few milliseconds, so only where there is likely to be a clock.
        if (notification.category !in ClockCategories && !sbn.isFromClock) return null
        @Suppress("DEPRECATION")
        val layout = notification.contentView ?: notification.bigContentView ?: return null
        val reading = clocks.read(layout) ?: return null
        val writtenAt = now - (System.currentTimeMillis() - sbn.postTime).coerceAtLeast(0L)
        val isPaused = reading.isRunning == false
        return Clock(
            clock =
                if (isPaused) Clocks.paused(reading.zeroElapsed, reading.countsDown, writtenAt)
                else Clocks.running(reading.zeroElapsed, reading.countsDown),
            label = reading.label,
            isFinished = reading.countsDown && !isPaused && reading.zeroElapsed <= now,
        )
    }

    // endregion

    // region Progress

    private fun progress(notification: Notification): Parsed? {
        val extras = notification.extras
        val max = extras.getInt(Notification.EXTRA_PROGRESS_MAX)
        val value = extras.getInt(Notification.EXTRA_PROGRESS)
        val isEndless = extras.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE)
        if (!notification.isLiveUpdate && !hasProgress(extras)) return null
        // A finished download often keeps its full bar for a while.
        if (!notification.isLasting && (max <= 0 || value >= max)) return null

        val title = extras.text(Notification.EXTRA_TITLE) ?: return null
        return Parsed(
            content = ActivityContent.Progress(
                title = title,
                detail = extras.text(Notification.EXTRA_TEXT).orEmpty(),
                fraction = if (max > 0 && !isEndless) (value.toFloat() / max).coerceIn(0f, 1f) else null,
                status = notification.critical(),
                segments = segments(notification),
                actions = labels(notification),
            ),
            tier = ActivityTier.NOTIFICATION,
            handles = handles(notification),
            picture = Picture(notification.getLargeIcon(), Art.Style.TILE),
            accent = accent(notification),
        )
    }

    /**
     * Android's own mark is missing once somebody has switched off live updates for the app, so that only the
     * island shows them. What the app asked for still tells.
     */
    private val Notification.isLiveUpdate: Boolean
        get() = has(Notification.FLAG_PROMOTED_ONGOING) ||
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA &&
            extras.getBoolean(Notification.EXTRA_REQUEST_PROMOTED_ONGOING) && hasPromotableCharacteristics()

    private fun hasProgress(extras: Bundle): Boolean =
        extras.getInt(Notification.EXTRA_PROGRESS_MAX) > 0 || extras.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE)

    private fun segments(notification: Notification): List<Float> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.BAKLAVA) return emptyList()
        val style = styleOf(notification) as? Notification.ProgressStyle ?: return emptyList()
        return style.progressSegments.map { it.length.toFloat() }.takeIf { it.size > 1 }.orEmpty()
    }

    // endregion

    // region Messages

    private fun message(sbn: StatusBarNotification): Parsed? {
        val notification = sbn.notification
        if (notification.isLasting) return null
        val style = NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(notification)
        if (style == null && notification.category !in MessageCategories) return null

        val extras = notification.extras
        val latest = style?.messages?.lastOrNull()
        val text = latest?.text.clean()
            ?: extras.text(Notification.EXTRA_BIG_TEXT)
            ?: extras.text(Notification.EXTRA_TEXT)
        val title = extras.text(Notification.EXTRA_TITLE)
        if (latest == null && text == null && title == null) return null
        val isHidden = text != null && text == hiddenText
        // Along with the text, Android takes away the name.
        val sender = latest?.person?.name.clean() ?: title ?: appName(sbn.packageName)
        val group = style?.conversationTitle.clean()?.takeIf { style?.isGroupConversation == true && it != sender }
        val reply = notification.actions.orEmpty().firstOrNull(::isReply)

        return Parsed(
            content = ActivityContent.Message(
                sender = sender,
                text = text?.take(MAX_TEXT) ?: context.getString(R.string.message_attachment),
                conversation = group,
                canReply = reply != null && !isHidden,
                isRedacted = isHidden,
                actions = labels(notification),
            ),
            tier = ActivityTier.NOTIFICATION,
            handles = handles(notification, reply),
            picture = Picture(
                latest?.person?.icon?.let { icon -> runCatching { icon.toIcon(context) }.getOrNull() } ?: notification.getLargeIcon(),
                Art.Style.ROUND,
            ),
            accent = accent(notification),
            stamp = 31 * (latest?.timestamp ?: notification.`when`).hashCode() + text.hashCode(),
            isOwn = style != null && latest != null && latest.person.isSameAs(style.user),
        )
    }

    /** Whatever else Android would pop up. Only asked for while the island takes that over. */
    fun popup(sbn: StatusBarNotification, ranking: Ranking): Parsed? {
        val notification = sbn.notification
        if (notification.has(Notification.FLAG_GROUP_SUMMARY) || isMedia(notification) || ranking.isSuspended) return null
        if (ranking.importance < NotificationManager.IMPORTANCE_HIGH) return null
        if (ranking.suppressedVisualEffects and NotificationManager.Policy.SUPPRESSED_EFFECT_PEEK != 0) return null
        val extras = notification.extras
        val title = extras.text(Notification.EXTRA_TITLE)
        val text = extras.text(Notification.EXTRA_BIG_TEXT) ?: extras.text(Notification.EXTRA_TEXT)
        if (title == null && text == null) return null
        val isHidden = text != null && text == hiddenText
        val reply = notification.actions.orEmpty().firstOrNull(::isReply)
        return Parsed(
            content = ActivityContent.Message(
                sender = title ?: appName(sbn.packageName),
                text = text?.take(MAX_TEXT).orEmpty(),
                canReply = reply != null && !isHidden,
                isRedacted = isHidden,
                actions = labels(notification),
                isGeneral = true,
            ),
            tier = ActivityTier.NOTIFICATION,
            handles = handles(notification, reply),
            picture = Picture(notification.getLargeIcon(), Art.Style.ROUND),
            accent = accent(notification),
            stamp = 31 * (31 * notification.`when`.hashCode() + title.hashCode()) + text.hashCode(),
        )
    }

    /** Messaging apps leave the sender out, or name the user, for messages the user wrote. */
    private fun Person?.isSameAs(user: Person): Boolean =
        this == null || (key != null && key == user.key)

    private fun isReply(action: Notification.Action): Boolean {
        if (action.remoteInputs?.any { it.allowFreeFormInput } != true) return false
        // Without a way to fill in the text, the answer would arrive empty.
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.S || action.actionIntent?.isImmutable == false
    }

    // endregion

    // region Shared

    private fun handles(notification: Notification, reply: Notification.Action? = null) = Handles(
        open = notification.contentIntent,
        closesWhenOpened = notification.has(Notification.FLAG_AUTO_CANCEL),
        buttons = notification.actions.orEmpty().map { it.actionIntent },
        reply = reply,
    )

    /** Buttons that need no further input. */
    private fun labels(notification: Notification): List<ActionLabel> =
        notification.actions.orEmpty().mapIndexedNotNull { index, action ->
            val title = action.title.clean()
            if (title == null || action.actionIntent == null || action.isContextual || !action.remoteInputs.isNullOrEmpty()) null
            else ActionLabel(index, title)
        }

    private fun accent(notification: Notification): Int? =
        notification.color.takeIf { it != Notification.COLOR_DEFAULT }?.let { ArtStore.readableOnBlack(it or OPAQUE) }

    private fun appName(packageName: String): String = AppInfo.label(context, packageName)

    private fun styleOf(notification: Notification): Notification.Style? = try {
        Notification.Builder.recoverBuilder(context, notification).style
    } catch (_: RuntimeException) {
        // The other app's resources may be out of reach.
        null
    }

    /** A few characters the app chose for the status bar, such as "5 min". */
    private fun Notification.critical(): String? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) shortCritical(this) else null

    @RequiresApi(Build.VERSION_CODES.BAKLAVA)
    private fun shortCritical(notification: Notification): String? = notification.shortCriticalText.clean()

    private fun Notification.whenElapsed(now: Long): Long = now + (`when` - System.currentTimeMillis())

    private fun Notification.has(flag: Int): Boolean = flags and flag != 0

    private val StatusBarNotification.isFromClock: Boolean get() = packageName.contains("clock", ignoreCase = true)

    /** There until the app takes it away, rather than an event to be read and dismissed. */
    private val Notification.isLasting: Boolean
        get() = has(Notification.FLAG_ONGOING_EVENT) || has(Notification.FLAG_FOREGROUND_SERVICE)

    private fun Bundle.text(key: String): String? = getCharSequence(key).clean()

    private fun Bundle.intent(key: String): PendingIntent? = BundleCompat.getParcelable(this, key, PendingIntent::class.java)

    private fun CharSequence?.clean(): String? = this?.toString()?.trim()?.takeIf(String::isNotEmpty)

    /** A string from the system itself, in the phone's language. */
    @Suppress("DiscouragedApi")
    private fun systemText(name: String): String? {
        val system = Resources.getSystem()
        val id = system.getIdentifier(name, "string", "android")
        return if (id == 0) null else try {
            system.getString(id)
        } catch (_: Resources.NotFoundException) {
            null
        }
    }

    // endregion

    private companion object {
        const val CALL_STYLE = "android.app.Notification\$CallStyle"

        /** Same values as in Notification.CallStyle, which older versions do not have. */
        const val CALL_TYPE_INCOMING = 1
        const val CALL_TYPE_ONGOING = 2
        const val CALL_TYPE_SCREENING = 3
        const val OPAQUE = 0xFF000000.toInt()

        /** More than the card can show. */
        const val MAX_TEXT = 600

        val ClockCategories = setOf(
            Notification.CATEGORY_STOPWATCH, Notification.CATEGORY_ALARM, Notification.CATEGORY_WORKOUT,
        )
        val MessageCategories = setOf(Notification.CATEGORY_MESSAGE, Notification.CATEGORY_EMAIL)

        /** Apps that show directions without saying so in the category. */
        val NavigationApps = setOf(
            "com.google.android.apps.maps",
            "com.google.android.apps.mapslite",
            "com.waze",
            "app.organicmaps",
            "com.mapswithme.maps.pro",
            "net.osmand",
            "net.osmand.plus",
            "com.here.app.maps",
            "com.sygic.aura",
            "com.tomtom.gplay.navapp",
            "ru.yandex.yandexnavi",
            "ru.yandex.yandexmaps",
            "com.citymapper.app.release",
        )
    }
}
