package app.isle.gestures

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.ViewConfiguration

/** Feeds Android touch events into a [GestureEngine] and supplies its timers and velocity. */
class TouchFeed(context: Context, listener: GestureEngine.Listener) {

    private val viewConfiguration = ViewConfiguration.get(context)
    private val handler = Handler(Looper.getMainLooper())
    private var velocity: VelocityTracker? = null
    private var pointerId = MotionEvent.INVALID_POINTER_ID
    private var downX = 0f
    private var downY = 0f

    private val timers = object : GestureEngine.Timers {
        private val longPress = Runnable { engine.onTimeout(GestureEngine.Timeout.LONG_PRESS) }
        private val singleTap = Runnable { engine.onTimeout(GestureEngine.Timeout.SINGLE_TAP) }

        private fun runnable(timeout: GestureEngine.Timeout) = when (timeout) {
            GestureEngine.Timeout.LONG_PRESS -> longPress
            GestureEngine.Timeout.SINGLE_TAP -> singleTap
        }

        override fun start(timeout: GestureEngine.Timeout, delayMs: Long) {
            handler.removeCallbacks(runnable(timeout))
            handler.postDelayed(runnable(timeout), delayMs)
        }

        override fun cancel(timeout: GestureEngine.Timeout) = handler.removeCallbacks(runnable(timeout))
    }

    val engine: GestureEngine = GestureEngine(
        GestureEngine.Config(
            touchSlop = viewConfiguration.scaledTouchSlop.toFloat(),
            doubleTapSlop = viewConfiguration.scaledDoubleTapSlop.toFloat(),
            longPressMs = ViewConfiguration.getLongPressTimeout().toLong(),
            doubleTapMs = ViewConfiguration.getDoubleTapTimeout().toLong(),
        ),
        timers,
        listener,
    )

    fun down(event: MotionEvent, ownsTaps: Boolean) {
        pointerId = event.getPointerId(0)
        downX = event.rawX
        downY = event.rawY
        velocity?.recycle()
        velocity = VelocityTracker.obtain()
        track(event)
        engine.down(event.rawX, event.rawY, event.eventTime, ownsTaps)
    }

    /** @return true when the event belongs to a drag of the engine. */
    fun move(event: MotionEvent): Boolean {
        val index = event.findPointerIndex(pointerId)
        if (index < 0) return engine.isDragging
        track(event)
        return engine.move(event.getRawX(index), event.getRawY(index), event.eventTime)
    }

    fun up(event: MotionEvent) {
        track(event)
        val (velocityX, velocityY) = currentVelocity()
        engine.up(event.rawX, event.rawY, event.eventTime, velocityX, velocityY)
        finish()
    }

    /** The finger that started the gesture left while others stayed: treat it as the end. */
    fun pointerUp(event: MotionEvent) {
        if (event.getPointerId(event.actionIndex) == pointerId) {
            engine.cancel()
            finish()
        }
    }

    fun cancel() {
        engine.cancel()
        finish()
    }

    /** @param event the ACTION_CANCEL, which carries the last position of the finger. */
    fun cancel(event: MotionEvent) {
        val (velocityX, velocityY) = averageVelocity(event)
        engine.cancel(event.rawX, event.rawY, velocityX, velocityY)
        finish()
    }

    /** A cancelled swipe is often too short for the tracker, which then reports no speed at all. */
    private fun averageVelocity(event: MotionEvent): Pair<Float, Float> {
        val seconds = (event.eventTime - event.downTime).coerceAtLeast(8L) / 1_000f
        val limit = viewConfiguration.scaledMaximumFlingVelocity.toFloat()
        return ((event.rawX - downX) / seconds).coerceIn(-limit, limit) to
            ((event.rawY - downY) / seconds).coerceIn(-limit, limit)
    }

    private fun currentVelocity(): Pair<Float, Float> {
        val tracker = velocity ?: return 0f to 0f
        tracker.computeCurrentVelocity(1_000, viewConfiguration.scaledMaximumFlingVelocity.toFloat())
        return tracker.getXVelocity(pointerId) to tracker.getYVelocity(pointerId)
    }

    /** Tracks screen positions, because the window may move underneath the finger. */
    private fun track(event: MotionEvent) {
        val onScreen = MotionEvent.obtain(event)
        onScreen.offsetLocation(event.rawX - event.x, event.rawY - event.y)
        velocity?.addMovement(onScreen)
        onScreen.recycle()
    }

    private fun finish() {
        velocity?.recycle()
        velocity = null
        pointerId = MotionEvent.INVALID_POINTER_ID
    }
}
