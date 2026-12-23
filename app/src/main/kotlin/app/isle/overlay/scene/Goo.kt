package app.isle.overlay.scene

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin

/**
 * The liquid neck between two circles, as two cubic curves joined by straight ends.
 *
 * Working out the neck analytically keeps the edge perfectly sharp and black on every API level.
 * The usual blur-and-threshold trick needs two full-size offscreen passes per frame and leaves a
 * soft edge that would not blend with the camera.
 */
data class Neck(
    val startA: Offset,
    val startHandleA: Offset,
    val endHandleA: Offset,
    val endA: Offset,
    val endB: Offset,
    val endHandleB: Offset,
    val startHandleB: Offset,
    val startB: Offset,
)

/**
 * Computes the neck between circle 1 and circle 2.
 *
 * @param strength 1 for a thick bridge, falling to 0 where it thins to a thread and snaps.
 * @return null when the circles are too far apart, or one swallows the other.
 */
fun gooNeck(
    center1: Offset,
    radius1: Float,
    center2: Offset,
    radius2: Float,
    strength: Float,
): Neck? {
    if (strength <= 0.01f || radius1 <= 0f || radius2 <= 0f) return null
    val dx = center2.x - center1.x
    val dy = center2.y - center1.y
    val distance = hypot(dx, dy)
    if (distance <= abs(radius1 - radius2) + 0.5f) return null

    // Half-angles covered by the overlap, if the circles still touch.
    val overlap1: Float
    val overlap2: Float
    if (distance < radius1 + radius2) {
        overlap1 = safeAcos(
            (radius1 * radius1 + distance * distance - radius2 * radius2) / (2 * radius1 * distance),
        )
        overlap2 = safeAcos(
            (radius2 * radius2 + distance * distance - radius1 * radius1) / (2 * radius2 * distance),
        )
    } else {
        overlap1 = 0f
        overlap2 = 0f
    }

    val pi = PI.toFloat()
    val axis = atan2(dy, dx)
    val tangent = safeAcos((radius1 - radius2) / distance)
    val spread = 0.55f * strength

    val angle1 = overlap1 + (tangent - overlap1) * spread
    val angle2 = pi - overlap2 - (pi - overlap2 - tangent) * spread

    val startA = center1.polar(axis + angle1, radius1)
    val startB = center1.polar(axis - angle1, radius1)
    val endA = center2.polar(axis + angle2, radius2)
    val endB = center2.polar(axis - angle2, radius2)

    val totalRadius = radius1 + radius2
    val span = (endA - startA).getDistance() / totalRadius
    val reach = min(spread * HANDLE_RATE, span) * min(1f, distance * 2f / totalRadius)
    val handle1 = radius1 * reach
    val handle2 = radius2 * reach
    val quarter = pi / 2f

    return Neck(
        startA = startA,
        startHandleA = startA.polar(axis + angle1 - quarter, handle1),
        endHandleA = endA.polar(axis + angle2 + quarter, handle2),
        endA = endA,
        endB = endB,
        endHandleB = endB.polar(axis - angle2 - quarter, handle2),
        startHandleB = startB.polar(axis - angle1 + quarter, handle1),
        startB = startB,
    )
}

private const val HANDLE_RATE = 2.4f

private fun safeAcos(value: Float): Float = acos(value.coerceIn(-1f, 1f))

private fun Offset.polar(angle: Float, radius: Float): Offset =
    Offset(x + cos(angle) * radius, y + sin(angle) * radius)

/**
 * Adds the neck in the same direction as [addSmoothRoundRect], clockwise. The two overlap, and a
 * neck running the other way would cut holes into the pill instead of joining it.
 */
internal fun Path.addNeck(neck: Neck) {
    moveTo(neck.startB.x, neck.startB.y)
    cubicTo(
        neck.startHandleB.x, neck.startHandleB.y,
        neck.endHandleB.x, neck.endHandleB.y,
        neck.endB.x, neck.endB.y,
    )
    lineTo(neck.endA.x, neck.endA.y)
    cubicTo(
        neck.endHandleA.x, neck.endHandleA.y,
        neck.startHandleA.x, neck.startHandleA.y,
        neck.startA.x, neck.startA.y,
    )
    close()
}
