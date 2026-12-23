package app.isle.core

/**
 * One thing the island can show.
 *
 * This is plain data on purpose. Bitmaps live in [app.isle.events.ArtStore] and pending intents in
 * the source that created the activity, so the state machine can be tested without Android and no
 * private handle travels further than it has to.
 */
data class LiveActivity(
    val id: String,
    val tier: ActivityTier,
    val content: ActivityContent,
    val appName: String = "",
    val packageName: String? = null,
    /** Key of the album art, avatar or app icon in the art store. */
    val artKey: String? = null,
    /** ARGB accent taken from the artwork or icon. Null means "use the theme". */
    val accent: Int? = null,
    val lifetime: Lifetime = Lifetime.Ongoing,
    /** A ringing call or a finished timer. Opens expanded and outranks everything else. */
    val urgent: Boolean = false,
    /** Monotonic time of the first post. Newer activities win inside the same tier. */
    val postedAt: Long = 0L,
)

sealed interface Lifetime {
    /** Stays until its source removes it. */
    data object Ongoing : Lifetime

    /** Peeks for [durationMs] and then leaves on its own. */
    data class Brief(val durationMs: Long) : Lifetime
}

val LiveActivity.isBrief: Boolean get() = lifetime is Lifetime.Brief

sealed interface ActivityContent {

    data class Call(
        val caller: String,
        val detail: String? = null,
        val phase: Phase,
        /** Runs from the moment the call connected. Null while ringing. */
        val clock: LiveClock? = null,
        val canAnswer: Boolean = false,
        val canDecline: Boolean = false,
        val canHangUp: Boolean = false,
        val isVideo: Boolean = false,
    ) : ActivityContent {
        enum class Phase { RINGING, ONGOING }
    }

    data class Timer(
        val label: String,
        val clock: LiveClock,
        val isFinished: Boolean = false,
        val actions: List<ActionLabel> = emptyList(),
    ) : ActivityContent

    data class Navigation(
        /** Distance to the next manoeuvre, already formatted by the navigation app. */
        val distance: String,
        val instruction: String,
        val eta: String? = null,
        val actions: List<ActionLabel> = emptyList(),
    ) : ActivityContent

    data class Media(
        val title: String,
        val artist: String,
        val isPlaying: Boolean,
        val playhead: Playhead,
        val canSeek: Boolean = false,
        val canSkipBack: Boolean = false,
        val canSkipForward: Boolean = false,
    ) : ActivityContent

    /** Deliveries, rides, downloads and anything else with an ongoing progress notification. */
    data class Progress(
        val title: String,
        val detail: String,
        /** 0..1, or null when the app does not know. */
        val fraction: Float?,
        /** Very short status such as "3 min", if the app supplied one. */
        val status: String? = null,
        /** Relative lengths of the journey's segments. Empty for a plain bar. */
        val segments: List<Float> = emptyList(),
        val actions: List<ActionLabel> = emptyList(),
    ) : ActivityContent

    data class Message(
        val sender: String,
        val text: String,
        val conversation: String? = null,
        val canReply: Boolean = false,
        /** The system hid the real text, for example because it contains a one-time code. */
        val isRedacted: Boolean = false,
        val delivery: Delivery = Delivery.NONE,
        /** Any other notification, shown here in place of Android's pop-up. */
        val isGeneral: Boolean = false,
        val actions: List<ActionLabel> = emptyList(),
    ) : ActivityContent {
        enum class Delivery { NONE, SENDING, SENT, FAILED }
    }

    data class System(val alert: SystemAlert) : ActivityContent
}

/** A button copied from a notification. [index] points back into the source's own action list. */
data class ActionLabel(val index: Int, val title: String)

sealed interface SystemAlert {
    data class Charging(val level: Int, val minutesToFull: Int? = null) : SystemAlert
    data class LowBattery(val level: Int) : SystemAlert
    data class Bluetooth(val device: String, val connected: Boolean) : SystemAlert
    data class Ringer(val mode: Mode) : SystemAlert {
        enum class Mode { SOUND, VIBRATE, SILENT }

        companion object {
            /** Android keeps silent mode to apps with access to Do Not Disturb, which Isle does not ask for. */
            val Selectable = listOf(Mode.SOUND, Mode.VIBRATE)
        }
    }
    data object Flashlight : SystemAlert
}

/**
 * A running or frozen clock, anchored to the monotonic clock so that changing the time of day or
 * the time zone never moves it.
 */
data class LiveClock(
    val anchorElapsed: Long,
    val countsDown: Boolean,
    /** Set while paused: the value to show instead of the running one. */
    val frozenMs: Long? = null,
    /** Full length of a countdown, when known. Drives the progress ring. */
    val totalMs: Long? = null,
) {
    val isRunning: Boolean get() = frozenMs == null

    /** Milliseconds to display. A countdown never goes below zero. */
    fun valueAt(nowElapsed: Long): Long = frozenMs
        ?: if (countsDown) (anchorElapsed - nowElapsed).coerceAtLeast(0L)
        else (nowElapsed - anchorElapsed).coerceAtLeast(0L)

    /** Whole seconds to display. Countdowns round up so "0:01" lasts until the end. */
    fun secondsAt(nowElapsed: Long): Long {
        val value = valueAt(nowElapsed)
        return if (countsDown) (value + 999L) / 1000L else value / 1000L
    }

    /** Time until [secondsAt] next changes, so the UI can sleep in between. */
    fun millisToNextTick(nowElapsed: Long): Long {
        val value = valueAt(nowElapsed)
        val remainder = value % 1000L
        return if (countsDown) (if (remainder == 0L) 1000L else remainder) else 1000L - remainder
    }
}

/** Playback position that advances by itself, so nothing has to poll the player. */
data class Playhead(
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val updatedAtElapsed: Long = 0L,
    val speed: Float = 0f,
) {
    fun positionAt(nowElapsed: Long): Long {
        val moved = positionMs + ((nowElapsed - updatedAtElapsed) * speed).toLong()
        return if (durationMs > 0) moved.coerceIn(0L, durationMs) else moved.coerceAtLeast(0L)
    }

    fun fractionAt(nowElapsed: Long): Float =
        if (durationMs <= 0) 0f else positionAt(nowElapsed).toFloat() / durationMs
}
