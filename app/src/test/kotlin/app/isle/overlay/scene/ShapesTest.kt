package app.isle.overlay.scene

import androidx.compose.ui.geometry.Offset
import org.junit.Test
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ShapesTest {

    // region Neck between pill and bubble

    private val pill = Offset(0f, 0f)
    private val bubble = Offset(130f, 0f)

    @Test
    fun `the neck starts and ends exactly on the two circles`() {
        for (distance in 20..200 step 10) for (strength in listOf(0.1f, 0.5f, 1f)) {
            val to = Offset(distance.toFloat(), 12f)
            val neck = gooNeck(pill, 50f, to, 48f, strength) ?: continue
            for (point in listOf(neck.startA, neck.startB)) assertEquals(50f, (point - pill).getDistance(), 0.05f)
            for (point in listOf(neck.endA, neck.endB)) assertEquals(48f, (point - to).getDistance(), 0.05f)
        }
    }

    @Test
    fun `the neck is symmetrical and gets thinner as it lets go`() {
        fun width(strength: Float) = assertNotNull(gooNeck(pill, 50f, bubble, 50f, strength)).let {
            assertEquals(it.startA.y, -it.startB.y, 0.01f)
            assertEquals(it.endA.y, -it.endB.y, 0.01f)
            abs(it.startA.y - it.startB.y)
        }
        assertTrue(width(1f) > width(0.5f) && width(0.5f) > width(0.1f))
    }

    @Test
    fun `no neck once it has snapped, or while the bubble is still inside`() {
        assertNull(gooNeck(pill, 50f, bubble, 50f, strength = 0f))
        assertNull(gooNeck(pill, 50f, Offset(3f, 0f), 40f, strength = 1f))
        assertNull(gooNeck(pill, 50f, bubble, 0f, strength = 1f))
    }

    // endregion

    // region Corners

    @Test
    fun `a pill has perfect semicircles`() {
        val corner = smoothCorner(radius = 60f, budget = 60f, smoothing = 0.6f)
        assertEquals(SmoothCorner(reach = 60f, radius = 60f, a = 0f, b = 0f, c = 0f, d = 0f, arcSweep = 90f), corner)
    }

    @Test
    fun `corners become continuous when there is room, and never overlap`() {
        for (budget in 90..400 step 5) {
            val corner = smoothCorner(radius = 89f, budget = budget.toFloat(), smoothing = 0.6f)
            assertTrue(corner.reach <= budget + 0.01f)
            assertTrue(corner.arcSweep in 35.9f..90f)
            // The pieces have to add up, or the outline would jump.
            val half = Math.toRadians(corner.arcSweep / 2.0)
            val arc = (sin(half) * corner.radius * sqrt(2.0)).toFloat()
            assertEquals(corner.reach, corner.a + corner.b + corner.c + corner.d + arc, 0.05f)
            assertTrue(cos(half) > 0)
        }
    }

    @Test
    fun `a radius that is too large is limited by the edges`() {
        assertEquals(40f, smoothCorner(radius = 400f, budget = 40f, smoothing = 0.6f).radius)
        assertEquals(0f, smoothCorner(radius = 10f, budget = 0f, smoothing = 0.6f).reach)
    }

    // endregion

    // region Drags

    @Test
    fun `a drag follows the finger at first and then resists`() {
        assertEquals(1f, rubberBand(1f, 200f), 0.01f)
        assertEquals(-rubberBand(80f, 200f), rubberBand(-80f, 200f))
        var last = 0f
        for (distance in 1..5_000) {
            val pulled = rubberBand(distance.toFloat(), 200f)
            assertTrue(pulled > last && pulled < 200f && pulled <= distance)
            last = pulled
        }
        assertEquals(0f, rubberBand(50f, 0f))
    }

    // endregion
}
