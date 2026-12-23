package app.isle.overlay.scene

import androidx.compose.runtime.Immutable
import androidx.compose.ui.geometry.Rect

/**
 * A rounded rectangle in pixels.
 *
 * x is measured from the centre of the idle pill and y from the top of the screen. The window keeps
 * its centre on the pill and its top on the screen edge, so a frame means the same thing whatever
 * size the window has. That is what lets the window be resized without the island jumping.
 */
@Immutable
data class Frame(
    val centerX: Float,
    val top: Float,
    val width: Float,
    val height: Float,
    val corner: Float,
) {
    val left: Float get() = centerX - width / 2f
    val right: Float get() = centerX + width / 2f
    val bottom: Float get() = top + height
    val centerY: Float get() = top + height / 2f

    fun toRect(): Rect = Rect(left, top, right, bottom)

    companion object {
        val Zero = Frame(0f, 0f, 0f, 0f, 0f)

        fun ofEdges(left: Float, right: Float, top: Float, height: Float, corner: Float): Frame =
            Frame((left + right) / 2f, top, right - left, height, corner)
    }
}

fun lerp(from: Float, to: Float, fraction: Float): Float = from + (to - from) * fraction

/** 0 below [start], 1 above [end] and a smooth S-curve in between. */
fun smoothstep(start: Float, end: Float, value: Float): Float {
    val t = ((value - start) / (end - start)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

/**
 * Follows the finger one to one at first and then resists, never passing [limit].
 * The slope at zero is exactly 1, so a drag starts without any slack.
 */
fun rubberBand(distance: Float, limit: Float): Float {
    if (limit <= 0f || distance == 0f) return 0f
    val magnitude = kotlin.math.abs(distance)
    val resisted = limit * (1f - 1f / (magnitude / limit + 1f))
    return if (distance < 0f) -resisted else resisted
}
