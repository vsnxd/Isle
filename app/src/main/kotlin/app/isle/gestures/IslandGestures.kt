package app.isle.gestures

import app.isle.core.ActivityContent
import app.isle.core.Cue
import app.isle.core.IslandEvent
import app.isle.core.IslandState
import app.isle.core.IslandStore
import app.isle.core.LiveActivity
import app.isle.core.mainActivity
import app.isle.overlay.Haptics
import app.isle.overlay.scene.IslandSceneController
import app.isle.overlay.scene.IslandStage

/**
 * Connects fingers to the island. Decides which action a gesture stands for, lets the scene follow
 * the finger meanwhile, and tells the state machine once the outcome is clear.
 */
internal class IslandGestures(
    private val stage: IslandStage,
    private val store: IslandStore,
    private val map: () -> GestureMap,
    private val actions: ActionRunner,
    private val haptics: Haptics,
    private val handover: ShadeHandover,
    private val density: Float,
) : GestureEngine.Listener {

    /** What the drag in progress will do if the finger lets go far enough along. */
    private class Drag(
        val direction: Direction,
        val action: IslandAction,
        val target: LiveActivity?,
        /** The part of the island that is under the finger and moves with it. */
        val scene: IslandSceneController,
    ) {
        var fired = false
        var pastPoint = false
    }

    private var drag: Drag? = null
    private var pressed: IslandSceneController? = null

    /** Set by a control, such as the seek bar, that wants sideways drags for itself. */
    var sidewaysClaimed = false

    private val state: IslandState get() = store.model.value.state
    private val isActive: Boolean get() = state !is IslandState.Idle

    private fun hitAt(x: Float, y: Float): IslandStage.Hit = stage.hitTest(x - (stage.layout?.anchor?.centerX ?: 0f), y)

    /** What the scene shows may be a moment behind, so for the island itself the state has the last word. */
    private fun IslandStage.Hit.activityNow(): LiveActivity? {
        if (place != IslandStage.Hit.Place.MAIN) return activity
        val current = state
        return if (current is IslandState.Split && activity?.id == current.bubble.id) current.bubble else current.mainActivity
    }

    /** With a card open, the pill above it only leads to the other activities. */
    private fun IslandStage.Hit.actionFor(direction: Direction, target: LiveActivity?): IslandAction =
        if (place == IslandStage.Hit.Place.PILL && direction == Direction.DOWN) IslandAction.EXPAND
        else actionFor(direction.gesture, target)

    private val isCard: Boolean
        get() = when (val current = state) {
            is IslandState.Expanded -> true
            is IslandState.Peek -> current.alert.content is ActivityContent.Message
            else -> false
        }

    private fun actionFor(gesture: Gesture, target: LiveActivity?): IslandAction =
        if (isActive) map().actionOn(gesture, target?.content, isCard) else map().actionFor(gesture, isActive = false)

    override fun wantsDoubleTap(x: Float, y: Float): Boolean =
        hitAt(x, y).let { hit ->
            val target = hit.activityNow()
            hit.place != IslandStage.Hit.Place.PILL && actionFor(Gesture.DOUBLE_TAP, target).appliesTo(target?.content)
        }

    override fun onPress(x: Float, y: Float) {
        pressed?.press(false)
        pressed = hitAt(x, y).scene.also { it.press(true) }
        if (state is IslandState.Peek) store.dispatch(IslandEvent.Held(true))
    }

    override fun onRelease() {
        pressed?.press(false)
        pressed = null
    }

    override fun onFinish() {
        sidewaysClaimed = false
        if (state is IslandState.Peek) store.dispatch(IslandEvent.Held(false))
    }

    override fun onTap(x: Float, y: Float) = perform(Gesture.TAP, x, y)

    override fun onDoubleTap(x: Float, y: Float) = perform(Gesture.DOUBLE_TAP, x, y)

    override fun onLongPress(x: Float, y: Float) = perform(Gesture.LONG_PRESS, x, y)

    private fun perform(gesture: Gesture, x: Float, y: Float) {
        val current = state
        // The background of the quick actions card is not a button for anything.
        if (current is IslandState.Expanded && current.mainActivity == null) return
        val hit = hitAt(x, y)
        val target = hit.activityNow()
        if (hit.place == IslandStage.Hit.Place.PILL) {
            if (target != null) store.dispatch(IslandEvent.Expand(target.id))
            return
        }
        val action = actionFor(gesture, target)
        if (current is IslandState.Expanded && action == IslandAction.EXPAND) return
        actions.run(action, target)
    }

    override fun onDragStart(direction: Direction, x: Float, y: Float): Boolean {
        val sideways = direction == Direction.LEFT || direction == Direction.RIGHT
        if (sideways && sidewaysClaimed) return false

        val current = state
        val hit = hitAt(x, y)
        val scene = hit.scene
        val target = hit.activityNow()
        val action = hit.actionFor(direction, target)
        drag = Drag(direction, action, target, scene)
        when (action) {
            IslandAction.EXPAND -> when {
                target == null -> scene.beginTug(firm = true)
                current is IslandState.Expanded -> scene.beginTug(firm = !opensMore(current, hit.place))
                // The bubble has no card of its own to pull open. It hands over to the main pill.
                current is IslandState.Split && target.id == current.bubble.id -> scene.beginTug(firm = false)
                else -> scene.beginExpand(target)
            }
            IslandAction.COLLAPSE_OR_DISMISS ->
                when {
                    current !is IslandState.Expanded -> scene.beginTug(firm = target == null)
                    // Of several cards only the last one goes back into the pill.
                    current.isFanned || hit.place != IslandStage.Hit.Place.MAIN -> scene.beginTug(firm = false)
                    else -> scene.beginCollapse(store.model.value.restingState())
                }
            IslandAction.NONE -> scene.beginTug(firm = true)
            IslandAction.BRING_BACK -> scene.beginTug(firm = store.model.value.dismissedLast == null)
            else -> scene.beginTug(firm = false)
        }
        return true
    }

    /** Whether pulling at an open card, or at the pill above it, brings out another card. */
    private fun opensMore(current: IslandState.Expanded, place: IslandStage.Hit.Place): Boolean = when (place) {
        IslandStage.Hit.Place.PILL -> true
        IslandStage.Hit.Place.MAIN -> current.others.isNotEmpty() && !current.isFanned && store.model.value.cards > 1
        IslandStage.Hit.Place.FAN -> false
    }

    override fun onDrag(dx: Float, dy: Float, heldMs: Long) {
        val current = drag ?: return
        current.scene.dragTo(dx, dy)
        val along = when (current.direction) {
            Direction.LEFT -> -dx
            Direction.RIGHT -> dx
            Direction.UP -> -dy
            Direction.DOWN -> dy
        }
        if (current.action.opensShade) {
            // The system may be about to let the real shade follow this finger. If it does not, open
            // the shade without waiting for the finger to lift.
            if (!current.fired && along > PULL_DP * density && !waitsForSystem(current, heldMs)) {
                current.fired = true
                actions.run(current.action, current.target)
            }
        } else if (current.action != IslandAction.NONE) {
            val past = current.scene.wouldCommit(dx, dy, 0f, 0f)
            if (past && !current.pastPoint) haptics.tick()
            current.pastPoint = past
        }
    }

    override fun onDragEnd(dx: Float, dy: Float, velocityX: Float, velocityY: Float) {
        val ended = drag ?: return
        drag = null
        val forwards = when (ended.direction) {
            Direction.LEFT -> dx < 0f && velocityX <= TURNED_BACK * density
            Direction.RIGHT -> dx > 0f && velocityX >= -TURNED_BACK * density
            Direction.UP -> dy < 0f && velocityY <= TURNED_BACK * density
            Direction.DOWN -> dy > 0f && velocityY >= -TURNED_BACK * density
        }
        val committed = forwards &&
            (ended.scene.wouldCommit(dx, dy, velocityX, velocityY) || ended.action.opensShade && dy > PULL_DP * density)
        val opensOrCloses = ended.action == IslandAction.EXPAND || ended.action == IslandAction.COLLAPSE_OR_DISMISS
        ended.scene.endDrag(velocityX, velocityY, committed && opensOrCloses)
        if (!committed || ended.fired) return

        when (ended.action) {
            IslandAction.NONE -> haptics.play(Cue.LIMIT)
            IslandAction.SWITCH_ACTIVITY -> {
                val step = if (ended.direction == Direction.RIGHT || ended.direction == Direction.DOWN) -1 else 1
                stage.main.hintSwitch(step.toFloat())
                store.dispatch(IslandEvent.Switch(step))
            }
            IslandAction.BRING_BACK -> {
                // It comes in from the side the finger came from, as if it was pulled back.
                if (ended.direction == Direction.LEFT) stage.main.hintSwitch(1f)
                if (ended.direction == Direction.RIGHT) stage.main.hintSwitch(-1f)
                store.dispatch(IslandEvent.BringBack)
            }
            else -> actions.run(ended.action, ended.target)
        }
    }

    override fun onDragCancel(dx: Float, dy: Float, velocityX: Float, velocityY: Float) {
        val lost = drag ?: return stage.main.cancelDrag()
        val scene = lost.scene
        drag = null
        val claimed = lost.direction == Direction.DOWN && handover.wasClaimed(dy, density)
        // Where the gesture has no meaning of its own, the system may keep the finger.
        val yields = lost.fired || lost.action == IslandAction.NONE || state is IslandState.Expanded
        if (!claimed || yields) return scene.cancelDrag()

        scene.endDrag(velocityX, velocityY, committed = lost.action == IslandAction.EXPAND)
        when (lost.action) {
            IslandAction.NOTIFICATION_SHADE -> handover.followUp { actions.run(lost.action) }
            IslandAction.QUICK_SETTINGS -> handover.takeBackAndOpen { actions.run(lost.action) }
            IslandAction.EXPAND -> {
                actions.run(lost.action, lost.target)
                handover.takeBack()
            }
            else -> handover.takeBack { actions.run(lost.action, lost.target) }
        }
    }

    private fun waitsForSystem(drag: Drag, heldMs: Long): Boolean =
        drag.direction == Direction.DOWN && handover.mayClaim(heldMs)

    private val IslandAction.opensShade: Boolean
        get() = this == IslandAction.NOTIFICATION_SHADE || this == IslandAction.QUICK_SETTINGS

    private companion object {
        /** Enough of a pull to mean it. */
        const val PULL_DP = 18f

        /** A finger moving back this fast, in dp per second, has changed its mind. */
        const val TURNED_BACK = 90f
    }
}
