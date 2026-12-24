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

    /**
     * Full card with controls.
     *
     * @param others what else is going on, the next one first. The card then hangs below the pill, which
     * goes on showing them. Empty when there is nothing else, or when only one activity is wanted.
     * @param isFanned the others have their cards open as well, one below the other
     */
    data class Expanded(
        val card: Card,
        val others: List<LiveActivity> = emptyList(),
        val isFanned: Boolean = false,
    ) : IslandState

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

    /**
     * Opens the card for [id], or for whatever the main pill shows when null. With a card open already,
     * another activity takes its place, and the open one itself brings out the cards of all others.
     */
    data class Expand(val id: String? = null) : IslandEvent

    data object Collapse : IslandEvent

    /** Put cards back one step, wave away an alert, or hide an activity until it next starts. */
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
     * @param cards how many cards fit below the pill. 0 leaves out all but the open one.
     */
    data class Configured(
        val order: List<ActivityTier>,
        val allowSplit: Boolean,
        val stacks: Boolean = false,
        val cards: Int = 0,
    ) : IslandEvent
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
    /** How many cards may be open at once. 0 when an open card is to be alone. */
    val cards: Int = 0,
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
            if (!stacks || state is IslandState.Peek || hanging) return emptyList()
            val items = visible
            val index = items.indexOfFirst { it.id == state.mainActivity?.id }
            if (index < 0) return emptyList()
            return (1..minOf(items.size - 1, MAX_EDGES)).map { items[(index + it) % items.size] }
        }

    /** The open card hangs below the pill, because there is more than one activity. */
    private val hanging: Boolean get() = (state as? IslandState.Expanded)?.others?.isNotEmpty() == true

    /** Cards open below the first one, from top to bottom. */
    val fan: List<LiveActivity>
        get() = (state as? IslandState.Expanded)?.takeIf { it.isFanned }?.others?.take(cards - 1).orEmpty()

    /** Everything that is going on but has no card open. */
    private val folded: List<LiveActivity>
        get() = (state as? IslandState.Expanded)?.others?.drop(fan.size).orEmpty()

    /** What the pill shows above an open card. Hidden when there is no pill besides the card. */
    val pill: IslandState
        get() {
            val items = folded
            return when {
                !hanging -> IslandState.Hidden
                items.isEmpty() -> IslandState.Idle
                items.size == 1 || !allowSplit -> IslandState.Compact(items[0])
                else -> IslandState.Split(items[0], items[1])
            }
        }

    /** Like [behind], for the pill above an open card. */
    val pillBehind: List<LiveActivity> get() = if (stacks) folded.drop(1).take(MAX_EDGES) else emptyList()

    /**
     * Edges between the pill and the card below it. The same while the card is pulled out and after all
     * cards are, so that it does not move because of them.
     */
    val edgesAboveCard: Int
        get() {
            val others = (state as? IslandState.Expanded)?.others?.size ?: (visible.size - 1)
            return if (stacks) (others - 1).coerceIn(0, MAX_EDGES) else 0
        }

    /** Activities whose card hangs below the pill, also while it is still being pulled out. */
    val hangs: Set<String>
        get() = buildSet {
            val items = visible
            if (cards > 0 && items.size > 1) items.mapTo(this) { it.id }
            if (hanging) state.mainActivity?.let { add(it.id) }
        }

    /** The card of [activity] together with what else is going on. */
    fun opened(activity: LiveActivity, isFanned: Boolean = false): IslandState.Expanded {
        val card = Card.Activity(activity)
        // Alerts come and go by themselves and have the island for themselves.
        if (cards == 0 || activity.id !in queue) return IslandState.Expanded(card)
        val items = visible
        val index = items.indexOfFirst { it.id == activity.id }
        val others = (1..items.size).map { items[(index + it).mod(items.size)] }.filterNot { it.id == activity.id }
        return IslandState.Expanded(card, others, isFanned && others.isNotEmpty() && cards > 1)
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
