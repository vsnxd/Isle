package app.isle.core

/** Everything the island can look like. Exactly one is active at a time. */
sealed interface IslandState {

    /** Not on screen, because of at least one [Blocker]. */
    data object Hidden : IslandState

    /** Small black pill hugging the camera. */
    data object Idle : IslandState

    /** Icon on the left, live info on the right. */
    data class Compact(val main: LiveActivity) : IslandState

    /** Main pill plus a detached bubble for a second activity. */
    data class Split(val main: LiveActivity, val bubble: LiveActivity) : IslandState

    /** Full card with controls. */
    data class Expanded(val card: Card) : IslandState

    /** Brief alert that collapses by itself. */
    data class Peek(val alert: LiveActivity) : IslandState
}

sealed interface Card {
    data class Activity(val activity: LiveActivity) : Card
    data object QuickActions : Card
}

/** The activity that gestures on the main pill or card apply to. */
val IslandState.mainActivity: LiveActivity?
    get() = when (this) {
        is IslandState.Compact -> main
        is IslandState.Split -> main
        is IslandState.Peek -> alert
        is IslandState.Expanded -> (card as? Card.Activity)?.activity
        IslandState.Idle, IslandState.Hidden -> null
    }

/** Reasons for the island to stay out of the way. */
enum class Blocker { TURNED_OFF, SCREEN_OFF, LOCK_SCREEN, FULLSCREEN, GAME, APP_RULE, LANDSCAPE }

sealed interface IslandEvent {
    /** A source added or updated an activity. */
    data class Posted(val activity: LiveActivity) : IslandEvent

    /** A source no longer has this activity. */
    data class Removed(val id: String) : IslandEvent

    /** Opens the card for [id], or for whatever the main pill shows when null. */
    data class Expand(val id: String? = null) : IslandEvent

    data object Collapse : IslandEvent

    /** Collapse a card, wave away an alert, or hide an activity until it next starts. */
    data class Dismiss(val id: String? = null) : IslandEvent

    /** Moves the main pill through the activities. +1 is the next one, -1 the previous. */
    data class Switch(val step: Int) : IslandEvent

    /** Shows the activity again that was dismissed last. */
    data object BringBack : IslandEvent

    data object OpenQuickActions : IslandEvent

    data object TouchedOutside : IslandEvent

    /** A finger is resting on the alert, so it must not disappear underneath. */
    data class Held(val held: Boolean) : IslandEvent

    data class PeekElapsed(val token: Long) : IslandEvent

    data class Blocked(val blockers: Set<Blocker>) : IslandEvent

    /** Another app came to the front. */
    data class Foreground(val packageName: String?) : IslandEvent

    /**
     * @param allowSplit shows a second activity in a bubble
     * @param stacks shows that there are more by the edges of a pile, see [IslandModel.behind]
     */
    data class Configured(val order: List<ActivityTier>, val allowSplit: Boolean, val stacks: Boolean = false) : IslandEvent
}

sealed interface IslandEffect {
    data class StartPeekTimer(val token: Long, val durationMs: Long) : IslandEffect
    data object StopPeekTimer : IslandEffect
    data class Play(val cue: Cue) : IslandEffect
}

/** Moments that deserve their own haptic. */
enum class Cue { EXPAND, COLLAPSE, DISMISS, SWITCH, LIMIT, PEEK }

data class IslandModel(
    val state: IslandState = IslandState.Idle,
    val queue: ActivityQueue = ActivityQueue(),
    /** Alerts waiting for their turn, most important first. */
    val waiting: List<LiveActivity> = emptyList(),
    /** The activity the user swiped to. Null means "whatever ranks highest". */
    val focusId: String? = null,
    /** Hidden by the user until they bring them back or the source removes them. In order, latest last. */
    val dismissed: Set<String> = emptySet(),
    val blockers: Set<Blocker> = emptySet(),
    /** Package of the app in front. What it has to say is on the screen already. */
    val foreground: String? = null,
    val allowSplit: Boolean = true,
    val stacks: Boolean = false,
    /** Opened by the machine rather than the user, so the machine may also close it. */
    val autoExpandedId: String? = null,
    val peekToken: Long = 0L,
    val peekHeld: Boolean = false,
) {
    /**
     * Ongoing activities the user has not dismissed, in priority order. Those of the app in front are left
     * out, because that app shows them itself. Only ringing gets through.
     */
    val visible: List<LiveActivity>
        get() = queue.items.filterNot { it.id in dismissed || it.isInFront }

    private val LiveActivity.isInFront: Boolean
        get() = !urgent && packageName != null && packageName == foreground

    /**
     * What lies under the activity on show when activities are stacked, the next one first. Never more
     * than the pile has edges, because beyond that it only matters that there are several.
     */
    val behind: List<LiveActivity>
        get() {
            if (!stacks || state is IslandState.Peek) return emptyList()
            val items = visible
            val index = items.indexOfFirst { it.id == state.mainActivity?.id }
            if (index < 0) return emptyList()
            return (1..minOf(items.size - 1, MAX_EDGES)).map { items[(index + it) % items.size] }
        }

    /** What [IslandEvent.BringBack] would show. Null when nothing that was dismissed is still going on. */
    val dismissedLast: LiveActivity?
        get() = dismissed.reversed().firstNotNullOfOrNull { id -> queue[id]?.takeUnless { it.isInFront } }

    /** Where the island goes when nothing is expanded or peeking. */
    fun restingState(): IslandState {
        if (blockers.isNotEmpty()) return IslandState.Hidden
        val items = visible
        if (items.isEmpty()) return IslandState.Idle
        val index = items.indexOfFirst { it.id == focusId }.coerceAtLeast(0)
        val main = items[index]
        return if (items.size == 1 || !allowSplit) IslandState.Compact(main)
        else IslandState.Split(main, bubble = items[(index + 1) % items.size])
    }

    private companion object {
        const val MAX_EDGES = 2
    }
}
