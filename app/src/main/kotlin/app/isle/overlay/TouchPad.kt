package app.isle.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.core.view.isVisible

/**
 * Takes the touches for the island on Android 11 and 12.
 *
 * A window there is touchable everywhere or nowhere. The one that shows the island is as wide as the
 * display, so it lets all touches through. This one is invisible, lies exactly over the island and
 * passes on what it gets.
 *
 * A single window that hugs the island would be simpler, but it would have to move whenever it grows.
 * Those versions move a window before its new picture is ready and animate the way there as well, so
 * the island would jump sideways each time.
 */
@SuppressLint("ViewConstructor") // Never inflated.
internal class TouchPad(
    context: Context,
    private val windowManager: WindowManager,
    private val island: View,
) : FrameLayout(context) {

    private val params = overlayParams("Isle touch").apply {
        flags = flags and WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH.inv()
        width = 1
        height = 1
    }
    private val islandOnScreen = IntArray(2)
    private var added = false
    private var touched = false
    private var leaving = false

    /** Has to come after the window of the island, because the later one lies on top. */
    fun add() {
        isVisible = false
        windowManager.addView(this, params)
        added = true
    }

    fun remove() {
        if (!added) return
        added = false
        windowManager.removeViewImmediate(this)
    }

    /** @param x middle of the area, measured from the middle of the display. */
    fun cover(x: Int, width: Int, height: Int) {
        leaving = false
        isVisible = true
        if (params.x == x && params.width == width && params.height == height) return
        params.x = x
        params.width = width
        params.height = height
        if (added) windowManager.updateViewLayout(this, params)
    }

    /** Takes no new touches. A finger that is already down stays connected until it lifts. */
    fun leave() {
        leaving = true
        if (!touched) isVisible = false
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) touched = true
        island.getLocationOnScreen(islandOnScreen)
        val passed = MotionEvent.obtain(event)
        passed.offsetLocation(event.rawX - event.x - islandOnScreen[0], event.rawY - event.y - islandOnScreen[1])
        island.dispatchTouchEvent(passed)
        passed.recycle()
        if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
            touched = false
            if (leaving) isVisible = false
        }
        return true
    }

    fun describe(): String = "${params.width}x${params.height} at ${params.x}, active=$isVisible"
}
