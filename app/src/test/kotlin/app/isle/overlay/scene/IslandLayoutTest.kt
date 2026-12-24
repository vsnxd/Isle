package app.isle.overlay.scene

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.Density
import app.isle.overlay.AnchorResolver
import app.isle.overlay.DisplayFacts
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class IslandLayoutTest {

    private val density = Density(2.625f)

    private fun layout(cutout: Rect?, width: Int = 1080, height: Int = 2400, statusBar: Int = 121) =
        IslandLayout(AnchorResolver.resolve(DisplayFacts(width, height, density.density, statusBar, cutout)), density)

    private val center = layout(Rect(501f, 44f, 579f, 122f))
    private val left = layout(Rect(40f, 40f, 110f, 110f))
    private val right = layout(Rect(970f, 40f, 1040f, 110f))
    private val none = layout(null)
    private val all = listOf(center, left, right, none)

    private fun IslandLayout.assertOnScreen(frame: Frame) {
        assertTrue(frame.left >= anchor.screenLeft - 0.01f, "left ${frame.left}")
        assertTrue(frame.right <= anchor.screenRight + 0.01f, "right ${frame.right}")
        assertTrue(frame.top >= 0f)
    }

    @Test
    fun `content keeps clear of the camera`() {
        val frame = center.sides(leadWidth = 60f, trailWidth = 130f)
        val camera = center.anchor.camera
        val leadEnd = frame.left + center.leadOffset() + 60f
        val trailStart = frame.right - center.trailInset() - 130f
        assertTrue(leadEnd < camera.left, "lead ends at $leadEnd")
        assertTrue(trailStart > camera.right, "trail starts at $trailStart")
    }

    @Test
    fun `beside a corner camera everything goes to the free side`() {
        val fromLeft = left.sides(60f, 130f)
        assertTrue(fromLeft.left + left.leadOffset() >= left.anchor.camera.right)
        assertEquals(left.idle.left, fromLeft.left, "the pill only grows away from the corner")
        val fromRight = right.sides(60f, 130f)
        assertTrue(fromRight.right - right.trailInset() <= right.anchor.camera.left)
        assertEquals(right.idle.right, fromRight.right)
    }

    @Test
    fun `a hanging card leaves room for the pill and the camera`() {
        for (layout in all) {
            val pill = layout.sides(60f, 130f)
            val card = layout.card(400f, layout.hangingTop)
            assertEquals(layout.cardGap, card.top - pill.bottom, 0.01f)
            if (layout !== none) assertTrue(card.top > layout.anchor.camera.bottom)
            layout.assertOnScreen(card)
        }
    }

    @Test
    fun `as many cards as the display has room for`() {
        assertEquals(4, center.cardsThatFit)
        assertEquals(1, layout(null, width = 2400, height = 1080).cardsThatFit, "a phone in landscape")
        assertEquals(1, layout(null, height = 500).cardsThatFit, "never none")
    }

    @Test
    fun `the bubble goes where there is room`() {
        assertEquals(1f, center.bubbleSide)
        assertEquals(1f, left.bubbleSide)
        assertEquals(-1f, right.bubbleSide)
    }

    @Test
    fun `under a low status bar the pill keeps off the edge of the screen`() {
        val low = layout(null, statusBar = 63)
        val frame = low.sides(60f, 130f)
        assertTrue(frame.top > 0f)
        assertTrue(frame.top <= low.idle.top, "it only grows downwards")
        assertTrue(frame.height > low.idle.height)
        // Around a camera at the very top there is no choice.
        assertEquals(0f, layout(Rect(480f, 0f, 600f, 60f), statusBar = 63).sides(60f, 130f).top)
    }

    @Test
    fun `beside a wide notch the text wins over the bubble`() {
        val notch = layout(Rect(263f, 0f, 818f, 171f))
        assertFalse(notch.hasRoomForBubble)
        assertTrue(notch.maxTrailWidth(withBubble = false) > 44f * density.density)
        for (layout in all) assertTrue(layout.hasRoomForBubble)
    }

    @Test
    fun `both sides of a centred camera are equally long, whatever they hold`() {
        // Phones place the hole a little off the middle now and then.
        val offCentre = layout(Rect(541f, 44f, 619f, 122f))
        for (layout in listOf(center, offCentre)) for ((lead, trail) in listOf(63f to 130f, 200f to 60f, 63f to 5_000f, 0f to 0f)) {
            val frame = layout.sides(lead, trail)
            val camera = layout.anchor.camera
            layout.assertOnScreen(frame)
            assertEquals(camera.left - frame.left, frame.right - camera.right, 0.01f, "$lead and $trail")
        }
    }

    @Test
    fun `the pill never gets smaller than the empty one and never leaves the screen`() {
        for (layout in all) for (lead in listOf(0f, 40f, 400f, 5_000f)) for (trail in listOf(0f, 40f, 400f, 5_000f)) {
            val frame = layout.sides(lead, trail)
            layout.assertOnScreen(frame)
            assertTrue(frame.left <= layout.idle.left && frame.right >= layout.idle.right)
        }
    }

    @Test
    fun `what fits is what may be asked for`() {
        for (layout in all) {
            val frame = layout.sides(layout.maxLeadWidth(), layout.maxTrailWidth(withBubble = false))
            layout.assertOnScreen(frame)
            assertTrue(layout.maxTrailWidth(withBubble = true) < layout.maxTrailWidth(withBubble = false))
        }
    }

    @Test
    fun `cards are centred on the screen, whatever the camera does`() {
        for (layout in all) {
            val card = layout.card(contentHeight = 500f)
            layout.assertOnScreen(card)
            assertEquals(540f, layout.anchor.centerX + card.centerX, 0.01f)
        }
        val tablet = layout(null, width = 2560, height = 1600)
        assertEquals(412f * density.density, tablet.card(500f).width, 0.01f)
    }

    @Test
    fun `a card starts where the pill was, so it grows out of the camera`() {
        assertEquals(center.idle.top, center.card(500f).top)
        assertTrue(center.cameraBand > 0f)
        assertEquals(0f, none.cameraBand)
    }

    @Test
    fun `a pill with content is tall enough to read`() {
        for (layout in all) assertTrue(layout.compactHeight >= 30f * density.density)
    }
}
