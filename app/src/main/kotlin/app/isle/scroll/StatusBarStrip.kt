package app.isle.scroll

import android.annotation.SuppressLint
import android.content.Context
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import androidx.core.view.isVisible
import app.isle.gestures.Direction
import app.isle.gestures.GestureEngine
import app.isle.gestures.ShadeHandover
import app.isle.gestures.TouchFeed
import app.isle.overlay.overlayParams

/**
 * The invisible strip across the status bar. A tap scrolls to the top and a downward swipe opens the
 * shade, which the strip would otherwise block.
 *
 * Switched off, its view is gone and the window with it, so the status bar gets its touches back.
 */
internal class StatusBarStrip(
    context: Context,
    private val windowManager: WindowManager,
    private val handover: ShadeHandover,
    private val callbacks: Callbacks,
) {
    interface Callbacks {
        fun onStripTapped(x: Int, downTime: Long)
        fun onPullDown(fromRightSide: Boolean)
        fun onTouchElsewhere()
    }

    private val pullDistance = PULL_DP * context.resources.displayMetrics.density
    private val params = overlayParams("Isle strip").apply {
        width = 1
        height = 1
    }
    private val view = StripView(context)
    private var added = false

    fun add() {
        windowManager.addView(view, params)
        added = true
    }

    fun remove() {
        if (!added) return
        added = false
        windowManager.removeViewImmediate(view)
    }

    /** The outermost column of pixels on either side stays free. [ShadeHandover] needs a way past the strip. */
    fun configure(displayWidth: Int, height: Int, active: Boolean) {
        view.isVisible = active
        val width = displayWidth - 2
        if (params.width == width && params.height == height) return
        params.width = width
        params.height = height
        if (added) windowManager.updateViewLayout(view, params)
    }

    fun describe(): String =
        "${params.width}x${params.height}, active=${view.isVisible}"

    @SuppressLint("ViewConstructor", "ClickableViewAccessibility")
    private inner class StripView(context: Context) : View(context), GestureEngine.Listener {

        private val feed = TouchFeed(context, this)
        private var downTime = 0L
        private var fromRight = false
        private var opened = false

        init {
            visibility = GONE
            // Nothing to see here for TalkBack. The island offers "scroll to top" as an action.
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            if (handover.isTakingBack) return true
            when (event.actionMasked) {
                MotionEvent.ACTION_OUTSIDE -> callbacks.onTouchElsewhere()
                MotionEvent.ACTION_DOWN -> {
                    downTime = event.downTime
                    feed.down(event, ownsTaps = true)
                }
                MotionEvent.ACTION_MOVE -> feed.move(event)
                MotionEvent.ACTION_POINTER_UP -> feed.pointerUp(event)
                MotionEvent.ACTION_UP -> feed.up(event)
                MotionEvent.ACTION_CANCEL -> feed.cancel(event)
            }
            return true
        }

        override fun wantsDoubleTap(x: Float, y: Float) = false

        override fun onTap(x: Float, y: Float) = callbacks.onStripTapped(x.toInt(), downTime)

        override fun onDragStart(direction: Direction, x: Float, y: Float): Boolean {
            opened = false
            fromRight = x > resources.displayMetrics.widthPixels / 2f
            return direction == Direction.DOWN
        }

        override fun onDrag(dx: Float, dy: Float, heldMs: Long) {
            // Quick swipes belong to the system, which lets the shade follow the finger. Slower ones
            // it leaves alone.
            if (dy > pullDistance && !handover.mayClaim(heldMs)) open()
        }

        override fun onDragEnd(dx: Float, dy: Float, velocityX: Float, velocityY: Float) {
            // A quick flick may lift off before it has travelled far.
            if (dy > pullDistance || velocityY > pullDistance * 12f) open()
        }

        override fun onDragCancel(dx: Float, dy: Float, velocityX: Float, velocityY: Float) {
            if (opened || !handover.wasClaimed(dy, resources.displayMetrics.density)) return
            opened = true
            // The system has the finger now and will open the notifications. Quick settings it leaves
            // to a second swipe, so those need the finger back.
            if (fromRight) handover.takeBackAndOpen { callbacks.onPullDown(fromRightSide = true) }
            else handover.followUp { callbacks.onPullDown(fromRightSide = false) }
        }

        private fun open() {
            if (opened) return
            opened = true
            callbacks.onPullDown(fromRight)
        }
    }

    private companion object {
        const val PULL_DP = 18f
    }
}
