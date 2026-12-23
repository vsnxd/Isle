package app.isle.gestures

import kotlin.math.abs
import kotlin.math.hypot

enum class Direction(val gesture: Gesture) {
    LEFT(Gesture.SWIPE_LEFT),
    RIGHT(Gesture.SWIPE_RIGHT),
    UP(Gesture.SWIPE_UP),
    DOWN(Gesture.SWIPE_DOWN),
}

/**
 * Turns finger positions into taps, long presses and drags.
 *
 * Plain Kotlin with injected timers, so every rule can be unit tested. Positions are screen
 * coordinates: the overlay window can be resized in the middle of a drag, and only screen
 * coordinates do not care. Times are those of the touches, not of their arrival: a busy phone can
 * report a finger going down and up at the same moment, however long it was held.
 */
class GestureEngine(
    private val config: Config,
    private val timers: Timers,
    private val listener: Listener,
) {
    data class Config(
        val touchSlop: Float,
        val doubleTapSlop: Float,
        val longPressMs: Long,
        val doubleTapMs: Long,
    )

    enum class Timeout { LONG_PRESS, SINGLE_TAP }

    /** The host calls [onTimeout] after the delay unless it is cancelled first. */
    interface Timers {
        fun start(timeout: Timeout, delayMs: Long)
        fun cancel(timeout: Timeout)
    }

    interface Listener {
        /** Asked on every tap. A single tap only waits while this is true. */
        fun wantsDoubleTap(x: Float, y: Float): Boolean
        fun onPress(x: Float, y: Float) {}
        fun onRelease() {}
        fun onTap(x: Float, y: Float)
        fun onDoubleTap(x: Float, y: Float) {}
        fun onLongPress(x: Float, y: Float) {}

        /** Return false to leave the gesture to whatever is underneath, such as a button. */
        fun onDragStart(direction: Direction, x: Float, y: Float): Boolean

        /** @param heldMs how long ago the finger touched down */
        fun onDrag(dx: Float, dy: Float, heldMs: Long) {}
        fun onDragEnd(dx: Float, dy: Float, velocityX: Float, velocityY: Float) {}

        /** The touch was taken away in the middle of a drag. Same values as [onDragEnd]. */
        fun onDragCancel(dx: Float, dy: Float, velocityX: Float, velocityY: Float) {}

        /** The finger is gone, however the gesture ended. */
        fun onFinish() {}
    }

    private enum class Phase {
        IDLE,

        /** Finger down, nothing decided. */
        PRESSED,

        /** Finger down on a child that handles its own taps. Only drags are of interest. */
        WATCHING,
        DRAGGING,

        /** Finger still down, but the gesture is over: long press fired or drag refused. */
        SPENT,
    }

    private class Tap(val x: Float, val y: Float, val time: Long)

    private var phase = Phase.IDLE
    private var downX = 0f
    private var downY = 0f
    private var downTime = 0L
    private var heldMs = 0L
    private var originX = 0f
    private var originY = 0f
    private var lastX = 0f
    private var lastY = 0f

    /** A first tap that may still become a double tap. */
    private var pendingTap: Tap? = null
    private var isSecondTap = false

    val isDragging: Boolean get() = phase == Phase.DRAGGING

    /**
     * @param ownsTaps false when the finger landed on a control. The engine then only looks for
     * drags and leaves tapping to the control. May be called again with true for the same touch, once
     * it turns out that no control wanted it.
     */
    fun down(x: Float, y: Float, time: Long, ownsTaps: Boolean) {
        downX = x
        downY = y
        downTime = time
        heldMs = 0L
        lastX = x
        lastY = y
        isSecondTap = false
        if (!ownsTaps) {
            // Says nothing about a first tap that is still waiting. Its time simply runs out.
            phase = Phase.WATCHING
            return
        }
        val first = pendingTap
        if (first != null) {
            stopWaiting()
            isSecondTap = time - first.time <= config.doubleTapMs &&
                hypot(x - first.x, y - first.y) <= config.doubleTapSlop
            // Too late, or somewhere else: the first tap was just a tap.
            if (!isSecondTap) listener.onTap(first.x, first.y)
        }
        phase = Phase.PRESSED
        listener.onPress(x, y)
        timers.start(Timeout.LONG_PRESS, config.longPressMs)
    }

    private fun stopWaiting() {
        timers.cancel(Timeout.SINGLE_TAP)
        pendingTap = null
    }

    /** @return true when the engine is dragging and the event must not reach any child. */
    fun move(x: Float, y: Float, time: Long): Boolean {
        hold(time)
        follow(x, y)
        return phase == Phase.DRAGGING
    }

    /** The timer of a long press may be late on a busy phone. The finger's own times are not. */
    private fun hold(time: Long) {
        heldMs = time - downTime
        if (phase == Phase.PRESSED && heldMs >= config.longPressMs) {
            timers.cancel(Timeout.LONG_PRESS)
            onTimeout(Timeout.LONG_PRESS)
        }
    }

    private fun follow(x: Float, y: Float) {
        lastX = x
        lastY = y
        when (phase) {
            Phase.PRESSED, Phase.WATCHING -> maybeStartDrag(x, y)
            Phase.DRAGGING -> listener.onDrag(x - originX, y - originY, heldMs)
            Phase.IDLE, Phase.SPENT -> Unit
        }
    }

    private fun maybeStartDrag(x: Float, y: Float) {
        val dx = x - downX
        val dy = y - downY
        val distance = hypot(dx, dy)
        if (distance <= config.touchSlop) return

        timers.cancel(Timeout.LONG_PRESS)
        val direction =
            if (abs(dx) > abs(dy)) (if (dx > 0f) Direction.RIGHT else Direction.LEFT)
            else (if (dy > 0f) Direction.DOWN else Direction.UP)
        val wasPressed = phase == Phase.PRESSED
        if (listener.onDragStart(direction, downX, downY)) {
            phase = Phase.DRAGGING
            // A tap must not go off in the middle of a drag.
            stopWaiting()
            // Start from where the slop was used up, so that the island does not jump to catch up.
            originX = downX + dx / distance * config.touchSlop
            originY = downY + dy / distance * config.touchSlop
            if (wasPressed) listener.onRelease()
            listener.onDrag(x - originX, y - originY, heldMs)
        } else {
            phase = Phase.SPENT
            if (wasPressed) listener.onRelease()
        }
    }

    fun up(x: Float, y: Float, time: Long, velocityX: Float, velocityY: Float) {
        hold(time)
        timers.cancel(Timeout.LONG_PRESS)
        val ended = phase
        phase = Phase.IDLE
        when (ended) {
            Phase.PRESSED -> {
                listener.onRelease()
                when {
                    isSecondTap -> listener.onDoubleTap(x, y)
                    listener.wantsDoubleTap(x, y) -> {
                        pendingTap = Tap(x, y, time)
                        timers.start(Timeout.SINGLE_TAP, config.doubleTapMs)
                    }
                    else -> listener.onTap(x, y)
                }
            }
            Phase.DRAGGING -> listener.onDragEnd(x - originX, y - originY, velocityX, velocityY)
            Phase.IDLE, Phase.WATCHING, Phase.SPENT -> Unit
        }
        isSecondTap = false
        if (ended != Phase.IDLE) listener.onFinish()
    }

    /**
     * The touch was taken away. In a quick swipe that can happen before the first movement has been
     * delivered, so [x] and [y] of the cancellation decide whether there was a drag. Its time says
     * nothing about the finger.
     */
    fun cancel(x: Float, y: Float, velocityX: Float, velocityY: Float) {
        follow(x, y)
        cancel(velocityX, velocityY)
    }

    fun cancel(velocityX: Float = 0f, velocityY: Float = 0f) {
        timers.cancel(Timeout.LONG_PRESS)
        val ended = phase
        phase = Phase.IDLE
        isSecondTap = false
        when (ended) {
            Phase.PRESSED -> listener.onRelease()
            Phase.DRAGGING -> listener.onDragCancel(lastX - originX, lastY - originY, velocityX, velocityY)
            Phase.IDLE, Phase.WATCHING, Phase.SPENT -> Unit
        }
        if (ended != Phase.IDLE) listener.onFinish()
    }

    fun onTimeout(timeout: Timeout) {
        when (timeout) {
            Timeout.LONG_PRESS -> if (phase == Phase.PRESSED) {
                phase = Phase.SPENT
                listener.onRelease()
                listener.onLongPress(downX, downY)
            }
            Timeout.SINGLE_TAP -> pendingTap?.let { tap ->
                pendingTap = null
                listener.onTap(tap.x, tap.y)
            }
        }
    }
}
