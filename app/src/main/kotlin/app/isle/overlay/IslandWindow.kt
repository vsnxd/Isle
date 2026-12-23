package app.isle.overlay

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Context
import android.graphics.Region
import android.os.Build
import android.view.Display
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.WindowManager.LayoutParams
import android.view.accessibility.AccessibilityManager
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import androidx.annotation.RequiresApi
import androidx.compose.ui.geometry.Rect
import androidx.core.view.isVisible
import app.isle.overlay.scene.IslandAnchor
import app.isle.overlay.scene.SceneBounds
import app.isle.overlay.scene.SceneHost
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * The overlay window around the island.
 *
 * It is as wide as the display, so only its height ever changes and the island never has to move along
 * with it. Whatever lies beside the island stays touchable: Android 13 and later have a touchable
 * region for that, earlier versions a [TouchPad].
 *
 * The window is resized once before motion and once after, never in between.
 */
internal class IslandWindow(
    context: Context,
    private val windowManager: WindowManager,
    /** Passed in, because Android 11 does not let a service ask its context for it. */
    display: Display,
    private val root: ViewGroup,
    private val owners: OverlayOwners,
    private val density: Float,
) : SceneHost {

    private val accessibility = context.getSystemService(AccessibilityManager::class.java)
    private val packageName = context.packageName
    private val params = overlayParams("Isle").apply {
        width = 1
        height = 1
    }

    /** Null from Android 13 on. */
    val pad: TouchPad? = if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) TouchPad(context, windowManager, root) else null
    private val peakRefreshRate = display.supportedModes.maxOfOrNull { it.refreshRate } ?: 0f

    private var anchor: IslandAnchor? = null
    private var touch: List<Rect> = emptyList()
    private var added = false
    private var typing = false

    /** A [BackCallback], typed loosely because its class does not exist before Android 13. */
    private var backCallback: BackHold? = null

    fun add() {
        root.visibility = View.GONE
        windowManager.addView(root, params)
        added = true
        pad?.add()
    }

    fun remove() {
        if (!added) return
        added = false
        pad?.remove()
        windowManager.removeViewImmediate(root)
    }

    /** Coordinates of the scene are relative to [next], so the window has to know it first. */
    fun moveTo(next: IslandAnchor) {
        anchor = next
        if (root.visibility != View.VISIBLE) return
        update {
            x = offsetOf(next)
            width = fullWidth(next)
        }
        // A resting island keeps its distance from the anchor, so nobody else will ask for this.
        routeTouches()
    }

    /**
     * Shows the window so that content can be measured. The scene only asks for space once it knows
     * how much, and it cannot know before the content has been laid out.
     */
    fun wake() {
        val anchor = anchor ?: return
        if (root.isVisible) return
        update {
            x = offsetOf(anchor)
            width = fullWidth(anchor)
            height = ceil(anchor.idle.bottom).toInt().coerceAtLeast(1)
        }
        touch = emptyList()
        routeTouches()
        root.visibility = View.VISIBLE
        owners.setVisible(true)
    }

    override suspend fun reserve(bounds: SceneBounds) {
        val anchor = anchor ?: return
        if (bounds.drawn.isEmpty) return
        wake()
        val neededWidth = fullWidth(anchor)
        val neededHeight = maxOf(ceil(bounds.drawn.bottom).toInt(), params.height)
        touch = bounds.touch
        update {
            width = neededWidth
            height = neededHeight
            preferFastest(true)
        }
        routeTouches()
        awaitSize(neededWidth, neededHeight)
    }

    override fun settle(bounds: SceneBounds) {
        touch = bounds.touch
        if (bounds.drawn.isEmpty) return sleep()
        update {
            // With room for a press or a nudge without another resize.
            height = ceil(bounds.drawn.bottom + SPARE_DP * density).toInt()
            preferFastest(false)
        }
        routeTouches()
    }

    private fun sleep() {
        if (root.visibility != View.VISIBLE) return
        root.visibility = View.GONE
        owners.setVisible(false)
        pad?.leave()
    }

    /**
     * Lets the reply field have the keyboard.
     *
     * While typing the window also takes touches outside of it. The keyboard sits in between, and a
     * tap on it must not be mistaken for a tap next to the card.
     */
    fun setTyping(next: Boolean) {
        if (typing == next) return
        typing = next
        update {
            val passive = LayoutParams.FLAG_NOT_FOCUSABLE or LayoutParams.FLAG_NOT_TOUCH_MODAL
            flags = if (next) flags and passive.inv() else flags or passive
        }
        routeTouches()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (next) backCallback = BackCallback(root) { onBack() } else backCallback?.release()
        }
    }

    var onBack: () -> Unit = {}

    /** A card with buttons is open. */
    var isOpen = false
        set(next) {
            if (field == next) return
            field = next
            checkReaders()
        }

    /** Someone may switch TalkBack on while a card is open, and then has to find it. */
    fun checkReaders() {
        pad?.let(::routeThrough)
    }

    /** Whether a touch at this position of the window is meant for the island. */
    fun isOnIsland(x: Float, y: Float): Boolean {
        val slop = TOUCH_SLOP_DP * density
        val fromMiddle = x - root.width / 2f
        return touch.any { fromMiddle in it.left - slop..it.right + slop && y in it.top - slop..it.bottom + slop }
    }

    fun describe(): String =
        "asked ${params.width}x${params.height} at ${params.x}, laid out ${root.width}x${root.height}, " +
            "visible=${root.isVisible}, ${owners.lifecycle.currentState}, typing=$typing, touch=$touch" +
            pad?.let { ", pad ${it.describe()}" }.orEmpty()

    // region Geometry

    private fun fullWidth(anchor: IslandAnchor): Int =
        evenCeil(2f * maxOf(anchor.centerX, anchor.screenWidth - anchor.centerX))

    private fun offsetOf(anchor: IslandAnchor): Int = (anchor.centerX - anchor.screenWidth / 2f).roundToInt()

    /** An even width has its centre on a pixel, so the island does not wobble by half of one. */
    private fun evenCeil(value: Float): Int = (ceil(value / 2f).toInt() * 2).coerceAtLeast(2)

    private fun Rect.union(other: Rect) = Rect(
        minOf(left, other.left), minOf(top, other.top), maxOf(right, other.right), maxOf(bottom, other.bottom),
    )

    // endregion

    // region Touch

    private fun routeTouches() = if (pad == null) applyTouchRegion() else routeThrough(pad)

    private fun applyTouchRegion() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val anchor = anchor ?: return
        val surface = root.rootSurfaceControl
        if (surface == null) {
            // Not attached yet. What counts then is the region at that time, not the one of now.
            root.post(::applyTouchRegion)
            return
        }
        val middle = fullWidth(anchor) / 2f
        val region = Region()
        for (rect in touch) {
            region.op(
                (rect.left + middle).roundToInt(),
                rect.top.roundToInt(),
                (rect.right + middle).roundToInt(),
                rect.bottom.roundToInt(),
                Region.Op.UNION,
            )
        }
        // Null means everything, which is what typing needs.
        surface.setTouchableRegion(region.takeUnless { typing })
    }

    /**
     * The keyboard and other accessibility services need the island's own window to take touches. As
     * wide as it is, it would block the app beside an open card, so everyone else gets the pad.
     */
    private fun routeThrough(pad: TouchPad) {
        val direct = typing || isOpen && isReadByOthers()
        update {
            flags = if (direct) flags and LayoutParams.FLAG_NOT_TOUCHABLE.inv() else flags or LayoutParams.FLAG_NOT_TOUCHABLE
        }
        val anchor = anchor
        val area = touch.reduceOrNull { all, rect -> all.union(rect) }
        if (direct || anchor == null || area == null) pad.leave()
        else pad.cover(offsetOf(anchor) + area.center.x.roundToInt(), evenCeil(area.width), ceil(area.bottom).toInt())
    }

    /** TalkBack, Switch Access, Voice Access and the like only see windows that take touches. */
    private fun isReadByOthers(): Boolean =
        accessibility.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
            .any { it.resolveInfo.serviceInfo.packageName != packageName }

    // endregion

    // region Window manager

    private inline fun update(change: LayoutParams.() -> Unit) {
        val before = LayoutParams().apply { copyFrom(params) }
        params.change()
        if (added && before.copyFrom(params) != 0) windowManager.updateViewLayout(root, params)
    }

    /**
     * Compose votes for the frame rate itself from Android 15 on. Earlier versions take a hint per
     * window, which only applies while something moves so that a resting island costs nothing.
     */
    private fun LayoutParams.preferFastest(moving: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) return
        preferredRefreshRate = if (moving) peakRefreshRate else 0f
    }

    private suspend fun awaitSize(width: Int, height: Int) {
        if (root.width >= width && root.height >= height) return
        withTimeoutOrNull(RESIZE_TIMEOUT_MS) {
            suspendCancellableCoroutine { continuation ->
                val listener = object : View.OnLayoutChangeListener {
                    override fun onLayoutChange(
                        view: View, left: Int, top: Int, right: Int, bottom: Int,
                        oldLeft: Int, oldTop: Int, oldRight: Int, oldBottom: Int,
                    ) {
                        if (right - left < width || bottom - top < height) return
                        root.removeOnLayoutChangeListener(this)
                        if (continuation.isActive) continuation.resume(Unit)
                    }
                }
                root.addOnLayoutChangeListener(listener)
                continuation.invokeOnCancellation { root.removeOnLayoutChangeListener(listener) }
            }
        }
    }

    // endregion

    private interface BackHold {
        fun release()
    }

    /** Takes the back gesture while the window has focus. Before Android 13 back is a key event. */
    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private class BackCallback(root: View, onBack: () -> Unit) : BackHold {
        private val dispatcher = root.findOnBackInvokedDispatcher()
        private val callback = OnBackInvokedCallback { onBack() }

        init {
            dispatcher?.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, callback)
        }

        override fun release() {
            dispatcher?.unregisterOnBackInvokedCallback(callback)
        }
    }

    private companion object {
        /** A window that never gets its size must not hold up the animation. */
        const val RESIZE_TIMEOUT_MS = 120L

        const val SPARE_DP = 40f

        /** Fingers are not that precise. Without this, a tap on the very edge would close a card. */
        const val TOUCH_SLOP_DP = 4f
    }
}
