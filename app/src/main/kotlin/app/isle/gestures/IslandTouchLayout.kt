package app.isle.gestures

import android.annotation.SuppressLint
import android.content.Context
import android.view.KeyEvent
import android.view.MotionEvent
import android.widget.FrameLayout

/**
 * Hosts the island's content and decides who gets each touch.
 *
 * Buttons, the seek bar and the text field keep their own touches. A swipe that begins on one of them
 * is taken over once it is clearly a swipe, so a card can be pushed closed from anywhere. Everything
 * else goes to the [GestureEngine].
 */
@SuppressLint("ViewConstructor")
class IslandTouchLayout(context: Context, listener: () -> GestureEngine.Listener) : FrameLayout(context) {

    private val feed by lazy(LazyThreadSafetyMode.NONE) { TouchFeed(context, listener()) }
    private var ownsTouch = false

    /** Start of the gesture in progress. Other events are the rest of one that began beside the island. */
    private var gesture = 0L

    /** Whether a touch at this position is meant for the island. The window can be larger than that. */
    var isOnIsland: (x: Float, y: Float) -> Boolean = { _, _ -> true }

    /** A touch landed outside the island. Android tells when, but not where. */
    var onTouchOutside: (downTime: Long) -> Unit = {}

    /** True for touches this app makes itself and must not react to. */
    var isEcho: () -> Boolean = { false }

    /** Back was pressed while the window had focus. Return true when it was used. */
    var onBack: () -> Boolean = { false }

    val isDragging: Boolean get() = feed.engine.isDragging

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (isEcho()) return true
        if (event.actionMasked == MotionEvent.ACTION_OUTSIDE || event.startsBesideIsland()) {
            onTouchOutside(event.downTime)
            return true
        }
        if (event.actionMasked == MotionEvent.ACTION_DOWN) gesture = event.downTime
        if (event.downTime != gesture) return true
        val handled = super.dispatchTouchEvent(event)
        val ended = event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL
        if (ended && !ownsTouch) feed.cancel()
        if (ended) ownsTouch = false
        return handled
    }

    /** While typing, for example, the window receives every touch on the screen. */
    private fun MotionEvent.startsBesideIsland(): Boolean =
        actionMasked == MotionEvent.ACTION_DOWN && !isOnIsland(x, y)

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean = when (event.actionMasked) {
        MotionEvent.ACTION_DOWN -> {
            // Assume a control will take it. onTouchEvent corrects this if none does.
            ownsTouch = false
            feed.down(event, ownsTaps = false)
            false
        }
        MotionEvent.ACTION_MOVE -> feed.move(event).also { if (it) ownsTouch = true }
        else -> false
    }

    @SuppressLint("ClickableViewAccessibility") // TalkBack uses the semantics inside the content.
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                ownsTouch = true
                feed.down(event, ownsTaps = true)
            }
            MotionEvent.ACTION_MOVE -> feed.move(event)
            MotionEvent.ACTION_POINTER_UP -> feed.pointerUp(event)
            MotionEvent.ACTION_UP -> feed.up(event)
            MotionEvent.ACTION_CANCEL -> feed.cancel(event)
        }
        return true
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP && onBack()) return true
        return super.dispatchKeyEvent(event)
    }
}
