package app.isle.gestures

import app.isle.core.ActivityContent
import app.isle.core.Cue
import app.isle.core.IslandEvent
import app.isle.core.IslandState
import app.isle.core.IslandStore
import app.isle.core.LiveActivity
import app.isle.core.mainActivity
import app.isle.overlay.Haptics
import app.isle.overlay.scene.HitTarget
import app.isle.overlay.scene.IslandSceneController

/**
 * Connects fingers to the island. Decides which action a gesture stands for, lets the scene follow
 * the finger meanwhile, and tells the state machine once the outcome is clear.
 */
internal class IslandGestures(
    private val scene: IslandSceneController,
    private val store: IslandStore,
    private val map: () -> GestureMap,
    private val actions: ActionRunner,
    private val haptics: Haptics,
    private val handover: ShadeHandover,
    private val density: Float,
) : GestureEngine.Listener {

    /** What the drag in progress will do if the finger lets go far enough along. */
    private class Drag(val direction: Direction, val action: IslandAction, val target: LiveActivity?) {
        var fired = false
        var pastPoint = false
    }

    private var drag: Drag? = null

    /** Set by a control, such as the seek bar, that wants sideways drags for itself. */
    var sidewaysClaimed = false

    private val state: IslandState get() = store.model.value.state
    private val isActive: Boolean get() = state !is IslandState.Idle

    private fun targetAt(x: Float, y: Float): LiveActivity? {
        val current = state
        val anchor = scene.layout?.anchor
        if (current is IslandState.Split && anchor != null && scene.hitTest(x - anchor.centerX, y) == HitTarget.BUBBLE) {
            return current.bubble
        }
        return current.mainActivity
    }

    private val isCard: Boolean
        get() = when (val current = state) {
            is IslandState.Expanded -> true
            is IslandState.Peek -> current.alert.content is ActivityContent.Message
            else -> false
        }

    private fun actionFor(gesture: Gesture, target: LiveActivity?): IslandAction =
        if (isActive) map().actionOn(gesture, target?.content, isCard) else map().actionFor(gesture, isActive = false)

    override fun wantsDoubleTap(x: Float, y: Float): Boolean =
        targetAt(x, y).let { actionFor(Gesture.DOUBLE_TAP, it).appliesTo(it?.content) }

    override fun onPress(x: Float, y: Float) {
        scene.press(true)
        if (state is IslandState.Peek) store.dispatch(IslandEvent.Held(true))
    }

    override fun onRelease() = scene.press(false)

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
        val target = targetAt(x, y)
        val action = actionFor(gesture, target)
        if (current is IslandState.Expanded && action == IslandAction.EXPAND) return
        actions.run(action, target)
    }

    override fun onDragStart(direction: Direction, x: Float, y: Float): Boolean {
        val sideways = direction == Direction.LEFT || direction == Direction.RIGHT
        if (sideways && sidewaysClaimed) return false

        val current = state
        val target = targetAt(x, y)
        val action = actionFor(direction.gesture, target)
        drag = Drag(direction, action, target)
        when (action) {
            IslandAction.EXPAND -> when {
                current is IslandState.Expanded || target == null -> scene.beginTug(firm = true)
                // The bubble has no card of its own to pull open. It hands over to the main pill.
                current is IslandState.Split && target.id == current.bubble.id -> scene.beginTug(firm = false)
                else -> scene.beginExpand(target)
            }
            IslandAction.COLLAPSE_OR_DISMISS ->
                if (current is IslandState.Expanded) scene.beginCollapse(store.model.value.restingState())
                else scene.beginTug(firm = target == null)
            IslandAction.NONE -> scene.beginTug(firm = true)
            IslandAction.BRING_BACK -> scene.beginTug(firm = store.model.value.dismissedLast == null)
            else -> scene.beginTug(firm = false)
        }
        return true
    }

    override fun onDrag(dx: Float, dy: Float, heldMs: Long) {
        val current = drag ?: return
        scene.dragTo(dx, dy)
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
            val past = scene.wouldCommit(dx, dy, 0f, 0f)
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
            (scene.wouldCommit(dx, dy, velocityX, velocityY) || ended.action.opensShade && dy > PULL_DP * density)
        val opensOrCloses = ended.action == IslandAction.EXPAND || ended.action == IslandAction.COLLAPSE_OR_DISMISS
        scene.endDrag(velocityX, velocityY, committed && opensOrCloses)
        if (!committed || ended.fired) return

        when (ended.action) {
            IslandAction.NONE -> haptics.play(Cue.LIMIT)
            IslandAction.SWITCH_ACTIVITY -> {
                val step = if (ended.direction == Direction.RIGHT || ended.direction == Direction.DOWN) -1 else 1
                scene.hintSwitch(step.toFloat())
                store.dispatch(IslandEvent.Switch(step))
            }
            IslandAction.BRING_BACK -> {
                // It comes in from the side the finger came from, as if it was pulled back.
                if (ended.direction == Direction.LEFT) scene.hintSwitch(1f)
                if (ended.direction == Direction.RIGHT) scene.hintSwitch(-1f)
                store.dispatch(IslandEvent.BringBack)
            }
            else -> actions.run(ended.action, ended.target)
        }
    }

    override fun onDragCancel(dx: Float, dy: Float, velocityX: Float, velocityY: Float) {
        val lost = drag ?: return scene.cancelDrag()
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
