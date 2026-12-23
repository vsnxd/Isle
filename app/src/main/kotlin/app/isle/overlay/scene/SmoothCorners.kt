package app.isle.overlay.scene

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Path
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/** Proportions of one continuous corner. See [smoothCorner]. */
data class SmoothCorner(
    /** How far the corner reaches along each edge. Equal to the radius for a plain round corner. */
    val reach: Float,
    val radius: Float,
    val a: Float,
    val b: Float,
    val c: Float,
    val d: Float,
    /** Degrees covered by the circular part in the middle. */
    val arcSweep: Float,
)

/**
 * A corner whose curvature ramps up gradually instead of starting abruptly at the arc.
 *
 * [smoothing] is reduced automatically when the edges are too short for it. A pill has no spare edge
 * at all, so it stays a perfect semicircle, and the corners become continuous by themselves as the
 * island opens into a card.
 */
fun smoothCorner(radius: Float, budget: Float, smoothing: Float): SmoothCorner {
    val r = min(radius, budget)
    if (r <= 0f) return SmoothCorner(0f, 0f, 0f, 0f, 0f, 0f, 0f)
    val amount = min(smoothing, budget / r - 1f).coerceAtLeast(0f)
    val reach = (1f + amount) * r
    val arcSweep = 90f * (1f - amount)
    val arcSection = (sin(radians(arcSweep / 2f)) * r * sqrt(2f))
    val alpha = (90f - arcSweep) / 2f
    val tangentLength = r * tan(radians(alpha / 2f))
    val theta = 45f * amount
    val c = tangentLength * cos(radians(theta))
    val d = c * tan(radians(theta))
    val b = (reach - arcSection - c - d) / 3f
    return SmoothCorner(reach, r, a = 2f * b, b = b, c = c, d = d, arcSweep = arcSweep)
}

private fun radians(degrees: Float): Float = degrees * (kotlin.math.PI.toFloat() / 180f)

/** Adds a rounded rectangle with continuous corners. */
internal fun Path.addSmoothRoundRect(rect: Rect, radius: Float, smoothing: Float = 0.6f) {
    val s = smoothCorner(radius, budget = min(rect.width, rect.height) / 2f, smoothing = smoothing)
    val (l, t, r, b) = rect
    val lead = s.a + s.b + s.c
    val start = (90f - s.arcSweep) / 2f
    val size = s.radius * 2f

    moveTo(l + s.reach, t)
    lineTo(r - s.reach, t)
    // Top right
    relativeCubicTo(s.a, 0f, s.a + s.b, 0f, lead, s.d)
    arcTo(Rect(r - size, t, r, t + size), -90f + start, s.arcSweep, false)
    relativeCubicTo(s.d, s.c, s.d, s.b + s.c, s.d, lead)
    lineTo(r, b - s.reach)
    // Bottom right
    relativeCubicTo(0f, s.a, 0f, s.a + s.b, -s.d, lead)
    arcTo(Rect(r - size, b - size, r, b), start, s.arcSweep, false)
    relativeCubicTo(-s.c, s.d, -(s.b + s.c), s.d, -lead, s.d)
    lineTo(l + s.reach, b)
    // Bottom left
    relativeCubicTo(-s.a, 0f, -(s.a + s.b), 0f, -lead, -s.d)
    arcTo(Rect(l, b - size, l + size, b), 90f + start, s.arcSweep, false)
    relativeCubicTo(-s.d, -s.c, -s.d, -(s.b + s.c), -s.d, -lead)
    lineTo(l, t + s.reach)
    // Top left
    relativeCubicTo(0f, -s.a, 0f, -(s.a + s.b), s.d, -lead)
    arcTo(Rect(l, t, l + size, t + size), 180f + start, s.arcSweep, false)
    relativeCubicTo(s.c, -s.d, s.b + s.c, -s.d, lead, -s.d)
    close()
}
