package app.isle.overlay

import androidx.compose.ui.geometry.Rect
import app.isle.overlay.scene.CameraSide
import app.isle.settings.Outline
import app.isle.settings.Placement
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class AnchorResolverTest {

    private val density = 2.625f
    private val center = DisplayFacts(1080, 2400, density, statusBarHeight = 121, topCutout = Rect(501f, 44f, 579f, 122f))
    private val left = center.copy(topCutout = Rect(40f, 40f, 110f, 110f))
    private val right = center.copy(topCutout = Rect(970f, 40f, 1040f, 110f))
    private val none = center.copy(topCutout = null)

    @Test
    fun `the empty island is a circle around a camera in the middle`() {
        val anchor = AnchorResolver.resolve(center)
        assertEquals(540f, anchor.centerX)
        assertEquals(CameraSide.CENTER, anchor.camera.side)
        assertTrue(anchor.idle.top < 44f && anchor.idle.bottom > 122f, "covers the hole from top to bottom")
        assertTrue(anchor.idle.width > 78f)
        assertEquals(anchor.idle.height, anchor.idle.width)
        assertEquals(83f, anchor.idle.centerY, 0.01f, "camera and circle have the same centre")
        assertEquals(83f, anchor.camera.centerY)
        assertEquals(anchor.idle.height / 2f, anchor.idle.corner, "round, not a box")
    }

    @Test
    fun `a pill around a corner camera stays on the screen`() {
        for ((facts, side) in listOf(left to CameraSide.START, right to CameraSide.END)) {
            val anchor = AnchorResolver.resolve(facts)
            assertEquals(side, anchor.camera.side)
            assertTrue(anchor.centerX + anchor.idle.left >= 0f, "$side")
            assertTrue(anchor.centerX + anchor.idle.right <= 1080f, "$side")
            val hole = checkNotNull(facts.topCutout)
            assertEquals(hole.left, anchor.centerX + anchor.camera.left, 0.01f, "the camera has not moved")
            assertTrue(anchor.idle.left <= anchor.camera.left && anchor.idle.right >= anchor.camera.right, "$side")
        }
    }

    @Test
    fun `without a camera the pill sits in the middle of the status bar`() {
        val anchor = AnchorResolver.resolve(none)
        assertEquals(540f, anchor.centerX)
        assertEquals(CameraSide.NONE, anchor.camera.side)
        assertEquals(121f / 2f, anchor.idle.centerY, 0.01f)
        assertTrue(anchor.idle.height < 121f)
        assertTrue(anchor.showIdle)
    }

    @Test
    fun `a phone on its side shows no empty pill, a tablet does`() {
        val sideways = DisplayFacts(2400, 1080, density, statusBarHeight = 74)
        assertTrue(sideways.isSideways)
        assertFalse(AnchorResolver.resolve(sideways).showIdle)
        val tablet = DisplayFacts(2560, 1600, 2f, statusBarHeight = 48)
        assertFalse(tablet.isSideways)
        assertTrue(AnchorResolver.resolve(tablet).showIdle)
    }

    @Test
    fun `corrections are in dp and move the pill, not the drawn camera`() {
        val before = AnchorResolver.resolve(center)
        val after = AnchorResolver.resolve(center, Placement(x = 10f, y = 4f, size = 2f))
        assertEquals(before.centerX + 10f * density, after.centerX, 0.01f)
        assertEquals(before.idle.width + 2f * density, after.idle.width, 0.01f)
        assertEquals(before.idle.height + 2f * density, after.idle.height, 0.01f)
        assertEquals(before.idle.centerY + 4f * density, after.idle.centerY, 0.01f)
    }

    @Test
    fun `no correction can push the pill off the screen`() {
        for (facts in listOf(center, left, right, none)) for (x in listOf(-9_000f, 9_000f)) for (y in listOf(-9_000f, 9_000f)) {
            val anchor = AnchorResolver.resolve(facts, Placement(x = x, y = y, size = -500f))
            assertTrue(anchor.centerX + anchor.idle.left >= 0f && anchor.centerX + anchor.idle.right <= facts.width)
            assertTrue(anchor.idle.top >= 0f && anchor.idle.bottom <= facts.height / 2f)
            assertTrue(anchor.idle.width > 0f && anchor.idle.height > 0f)
        }
    }

    @Test
    fun `without a camera it is a circle too, but a wide cutout is still covered`() {
        val round = AnchorResolver.resolve(none).idle
        assertEquals(round.height, round.width)
        val notch = Rect(263f, 0f, 818f, 100f)
        val wide = AnchorResolver.resolve(center.copy(topCutout = notch))
        assertTrue(wide.idle.width >= notch.width && wide.idle.height >= notch.height)
        assertTrue(wide.idle.width > wide.idle.height)
    }

    @Test
    fun `a hole that is reported up to the edge of the screen still gets a circle around itself`() {
        val anchor = AnchorResolver.resolve(center.copy(topCutout = Rect(501f, 0f, 579f, 122f)))
        assertEquals(AnchorResolver.resolve(center).idle, anchor.idle)
    }

    @Test
    fun `an outline makes the circle larger instead of covering the gap to the camera`() {
        val plain = AnchorResolver.resolve(center)
        val outline = Outline(enabled = true, thickness = 2f)
        val ringed = AnchorResolver.resolve(center, outline = outline)
        assertEquals(2f * density, ringed.ring)
        assertEquals(plain.idle.width + 4f * density, ringed.idle.width, 0.01f)
        assertEquals(plain.idle.centerY, ringed.idle.centerY, 0.01f)
        assertEquals(plain.camera, ringed.camera, "content may come as close as before")
        assertEquals(0f, plain.ring)

        val kept = AnchorResolver.resolve(center, outline = outline.copy(always = true))
        assertEquals(kept.idle.left, kept.camera.left, 0.01f, "content keeps clear of an outline that stays")
        assertEquals(kept.idle.right, kept.camera.right, 0.01f)
    }

    @Test
    fun `corrections belong to a display, not to its rotation`() {
        assertEquals(center.signature, DisplayFacts(2400, 1080, density, 74).signature)
        assertNotEquals(center.signature, DisplayFacts(2208, 1840, density, 110).signature)
    }
}
