package app.isle.overlay.scene

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class HeaderPlacementTest {

    private val hero = 150f
    private val middleCamera = CardInsets(center = 92f, start = 47f, end = 47f)
    private val noCamera = CardInsets(47f, 47f, 47f)

    @Test
    fun `artwork, text and buttons share one centre line`() {
        for (insets in listOf(middleCamera, noCamera, CardInsets(92f, 92f, 92f))) for (text in listOf(50f, 108f, 180f)) for (side in listOf(0f, 68f, 136f)) {
            val at = HeaderPlacement.of(insets, hero, text, side)
            val line = at.hero + hero / 2f
            assertEquals(line, at.text + text / 2f, 0.01f)
            assertEquals(line, at.trailing + side / 2f, 0.01f)
            assertTrue(at.text >= insets.center - 0.01f && at.hero >= insets.start - 0.01f, "$insets $text: $at")
            assertTrue(at.height >= at.hero + hero && at.height >= at.text + text)
        }
    }

    @Test
    fun `buttons larger than the rest stay inside the card`() {
        val at = HeaderPlacement.of(noCamera, hero, text = 50f, trailing = 400f)
        assertEquals(47f, at.trailing)
        assertEquals(447f, at.height)
    }
}
