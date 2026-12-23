package app.isle.overlay

import androidx.compose.ui.unit.Density
import app.isle.overlay.scene.IslandLayout
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class IslandScaleTest {

    @Test
    fun `the reference phone keeps its own dp`() {
        assertEquals(IslandScale.plain(2.625f), IslandScale.of(1080, 2.625f, 1080, 2.625f))
    }

    @Test
    fun `the island covers the same share of the display at every resolution`() {
        val shares = listOf(
            IslandScale.of(1440, 4f, 1440, 4f).unit / 1440, // full resolution
            IslandScale.of(1080, 3f, 1440, 4f).unit / 1080, // lower, with a density to match
            IslandScale.of(1080, 4f, 1440, 4f).unit / 1080, // lower, density left alone
            IslandScale.of(720, 2f, 1440, 4f).unit / 720,
        )
        for (share in shares) assertEquals(shares.first(), share, 1e-6f)
    }

    @Test
    fun `narrow phones get a smaller island and tablets a larger one, within limits`() {
        fun factor(widthDp: Int) = IslandScale.of(widthDp * 2, 2f, widthDp * 2, 2f).unit / 2f
        assertEquals(0.87f, factor(360), 0.011f)
        assertEquals(0.85f, factor(280), 0.001f)
        assertEquals(1.3f, factor(800), 0.001f)
        assertTrue(factor(360) < factor(411) && factor(411) < factor(480))
    }

    @Test
    fun `the chosen display size still counts`() {
        val normal = IslandScale.of(1080, 2.625f, 1080, 2.625f)
        val larger = IslandScale.of(1080, 3.125f, 1080, 2.625f)
        assertEquals(3.125f / 2.625f, larger.unit / normal.unit, 1e-4f)
    }

    @Test
    fun `fingers do not shrink with the island`() {
        val small = IslandScale.of(1080, 3f, 1080, 3f)
        assertTrue(small.unit < 3f)
        assertEquals(48f * 3f, small.minTouch)
        val facts = DisplayFacts(1080, 2340, 3f, statusBarHeight = 90, scale = small)
        assertEquals(144f, IslandLayout(AnchorResolver.resolve(facts), Density(small.unit), small.minTouch).minTouch)
    }

    @Test
    fun `a large island does not outgrow a low status bar`() {
        val scale = IslandScale.of(1600, 2f, 1600, 2f)
        val pill = AnchorResolver.resolve(DisplayFacts(1600, 2560, 2f, statusBarHeight = 48, scale = scale)).idle
        assertTrue(pill.height <= 48f, "${pill.height}")
        assertEquals(pill.height, pill.width)
    }

    @Test
    fun `nonsense from the system falls back to plain dp`() {
        assertEquals(IslandScale.plain(3f), IslandScale.of(1080, 3f, 0, 0f))
    }
}
