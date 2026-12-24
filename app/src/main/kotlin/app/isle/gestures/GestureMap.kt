package app.isle.gestures

import app.isle.core.ActivityContent
import kotlinx.serialization.Serializable

@Serializable
enum class Gesture { TAP, DOUBLE_TAP, LONG_PRESS, SWIPE_LEFT, SWIPE_RIGHT, SWIPE_UP, SWIPE_DOWN }

/** Everything a gesture or a quick action can do. */
@Serializable
enum class IslandAction {
    NONE,
    SCROLL_TO_TOP,
    OPEN_APP,
    EXPAND,
    COLLAPSE_OR_DISMISS,
    SWITCH_ACTIVITY,
    BRING_BACK,
    QUICK_ACTIONS,
    NOTIFICATION_SHADE,
    QUICK_SETTINGS,
    PLAY_PAUSE,
    NEXT_TRACK,
    PREVIOUS_TRACK,
    FLASHLIGHT,
    RINGER,
    SCREENSHOT,
    LOCK_SCREEN,
    POWER_MENU,
    RECENTS,
    ISLE_SETTINGS,
    ;

    /** Actions that make no sense while nothing is playing, open, or showing. */
    val needsActivity: Boolean
        get() = this in setOf(
            OPEN_APP, EXPAND, COLLAPSE_OR_DISMISS, SWITCH_ACTIVITY, PLAY_PAUSE, NEXT_TRACK, PREVIOUS_TRACK,
        )

    /** Media actions do nothing on, say, a timer. That decides whether a tap has to wait. */
    fun appliesTo(content: ActivityContent?): Boolean = when (this) {
        NONE -> false
        PLAY_PAUSE, NEXT_TRACK, PREVIOUS_TRACK -> content is ActivityContent.Media
        else -> true
    }
}

/** What each gesture does, separately for the empty pill and for a pill that shows something. */
@Serializable
data class GestureMap(
    val idle: Map<Gesture, IslandAction> = DefaultIdle,
    val active: Map<Gesture, IslandAction> = DefaultActive,
) {
    fun actionFor(gesture: Gesture, isActive: Boolean): IslandAction =
        if (isActive) active[gesture] ?: DefaultActive.getValue(gesture)
        else idle[gesture] ?: DefaultIdle.getValue(gesture)

    /**
     * What a gesture does on an activity. A tap depends on what it lands on:
     *
     * - Music opens its controls. On the open card only the artwork leads to the app, so that a finger
     *   that misses a button does not end up there.
     * - Any other open card, and a message, belongs to its app and opens it.
     * - Everything else scrolls to the top, as on the empty pill.
     *
     * Another choice in the settings always wins on the pill.
     *
     * A long press may open the quick actions, but not in place of a message or a ringing call. Those would
     * be gone before anybody could answer, so there it opens the card.
     */
    fun actionOn(gesture: Gesture, content: ActivityContent?, isCard: Boolean): IslandAction {
        val chosen = actionFor(gesture, isActive = true)
        if (chosen == IslandAction.QUICK_ACTIONS && gesture == Gesture.LONG_PRESS && content.waitsForAnswer) return IslandAction.EXPAND
        if (gesture != Gesture.TAP) return chosen
        val isDefault = chosen == IslandAction.SCROLL_TO_TOP
        return when {
            content is ActivityContent.Media && isCard && (isDefault || chosen == IslandAction.OPEN_APP) -> IslandAction.NONE
            !isDefault -> chosen
            content is ActivityContent.Media -> IslandAction.EXPAND
            isCard -> IslandAction.OPEN_APP
            else -> chosen
        }
    }

    /** Whether holding an activity opens the quick actions, as it does on the empty island. */
    val holdsForQuickActions: Boolean
        get() = actionFor(Gesture.LONG_PRESS, isActive = true) == IslandAction.QUICK_ACTIONS

    private val ActivityContent?.waitsForAnswer: Boolean
        get() = this is ActivityContent.Message ||
            this is ActivityContent.Call && phase == ActivityContent.Call.Phase.RINGING

    fun with(gesture: Gesture, isActive: Boolean, action: IslandAction): GestureMap =
        if (isActive) copy(active = active + (gesture to action)) else copy(idle = idle + (gesture to action))

    companion object {
        val DefaultIdle: Map<Gesture, IslandAction> = mapOf(
            Gesture.TAP to IslandAction.SCROLL_TO_TOP,
            Gesture.LONG_PRESS to IslandAction.QUICK_ACTIONS,
            Gesture.SWIPE_LEFT to IslandAction.BRING_BACK,
            Gesture.SWIPE_RIGHT to IslandAction.BRING_BACK,
            Gesture.SWIPE_UP to IslandAction.NONE,
            Gesture.SWIPE_DOWN to IslandAction.NOTIFICATION_SHADE,
            // Off until the user picks an action. While it is off a single tap never has to wait.
            Gesture.DOUBLE_TAP to IslandAction.NONE,
        )
        val DefaultActive: Map<Gesture, IslandAction> = mapOf(
            // The same as on the empty pill, so that scrolling up never depends on what is showing.
            Gesture.TAP to IslandAction.SCROLL_TO_TOP,
            Gesture.LONG_PRESS to IslandAction.EXPAND,
            Gesture.SWIPE_LEFT to IslandAction.SWITCH_ACTIVITY,
            Gesture.SWIPE_RIGHT to IslandAction.SWITCH_ACTIVITY,
            Gesture.SWIPE_UP to IslandAction.COLLAPSE_OR_DISMISS,
            Gesture.SWIPE_DOWN to IslandAction.EXPAND,
            Gesture.DOUBLE_TAP to IslandAction.PLAY_PAUSE,
        )

        /** Choices offered in settings. The empty pill has no activity to act on. */
        fun choices(isActive: Boolean): List<IslandAction> =
            IslandAction.entries.filter { isActive || !it.needsActivity }
    }
}
