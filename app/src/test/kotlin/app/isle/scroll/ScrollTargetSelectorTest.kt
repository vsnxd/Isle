package app.isle.scroll

import app.isle.scroll.ScrollTargetSelector.Axis
import app.isle.scroll.ScrollTargetSelector.axisOf
import app.isle.scroll.ScrollTargetSelector.select
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ScrollTargetSelectorTest {

    private val screen = Bounds(0, 0, 1080, 2400)

    private fun node(index: Int, bounds: Bounds = screen, parent: Int? = null, className: String = "android.view.View") =
        ScrollCandidate(index = index, parent = parent, bounds = bounds, className = className, canScrollForward = true)

    private fun select(vararg nodes: ScrollCandidate, minArea: Long = 0L) = select(nodes.toList(), minArea).map { it.index }

    // region Which one

    @Test
    fun `nothing scrollable gives nothing to do`() {
        assertTrue(select().isEmpty())
    }

    @Test
    fun `the largest vertical list wins`() {
        val menu = node(0, Bounds(0, 0, 300, 2400), className = "android.widget.ListView")
        val feed = node(1, Bounds(300, 0, 1080, 2400), className = "android.widget.ListView")
        assertEquals(listOf(1), select(menu, feed))
    }

    @Test
    fun `carousels are ignored, however large`() {
        val pager = node(0, screen, className = "androidx.viewpager.widget.ViewPager")
        val carousel = node(1, Bounds(0, 200, 1080, 700), parent = 0)
        val list = node(2, Bounds(0, 1700, 1080, 2400), parent = 0, className = "android.widget.ScrollView")
        assertEquals(listOf(2), select(pager, carousel, list))
    }

    @Test
    fun `a screen with nothing but carousels has no target`() {
        assertTrue(select(node(0, Bounds(0, 300, 1080, 600)), node(1, Bounds(0, 900, 1080, 1200))).isEmpty())
    }

    @Test
    fun `sliders answer to scrolling too, but are not lists`() {
        val brightness = node(0, Bounds(500, 0, 600, 2400)).copy(canScrollUp = true, canScrollBackward = true, hasRange = true)
        assertTrue(select(brightness).isEmpty())
    }

    @Test
    fun `small scrolling boxes do not count`() {
        val terms = node(0, Bounds(100, 100, 400, 400), className = "android.widget.ScrollView")
        assertTrue(select(terms, minArea = screen.area / 12).isEmpty())
    }

    @Test
    fun `only the part on screen counts`() {
        val offScreen = Bounds(1080, 0, 2160, 2400).intersect(screen)
        assertEquals(0L, offScreen.area)
        assertEquals(listOf(1), select(node(0, offScreen, className = "android.widget.ListView"), node(1, Bounds(0, 1200, 1080, 2400), className = "android.widget.ListView")))
    }

    // endregion

    // region Lists inside pages

    @Test
    fun `a list inside a page of the same size goes first, then the page`() {
        val page = node(0, className = "androidx.core.widget.NestedScrollView").copy(canScrollUp = true)
        val list = node(1, parent = 0).copy(canScrollUp = true)
        assertEquals(listOf(1, 0), select(page, list))
    }

    @Test
    fun `a list that is at its top leaves the way to the page around it`() {
        val page = node(0, className = "android.widget.ScrollView").copy(canScrollBackward = true)
        val list = node(1, parent = 0).copy(canScrollDown = true)
        assertEquals(listOf(0), select(page, list))
    }

    @Test
    fun `sideways containers in between are skipped`() {
        val page = node(0, className = "android.widget.ScrollView")
        val pager = node(1, Bounds(0, 400, 1080, 2400), parent = 0).copy(canScrollLeft = true)
        val list = node(2, Bounds(0, 401, 1080, 2400), parent = 1).copy(canScrollUp = true)
        val chosen = select(listOf(page.copy(bounds = Bounds(0, 0, 1080, 1500)), pager, list), 0L)
        assertEquals(listOf(2, 0), chosen.map { it.index })
    }

    // endregion

    // region Direction

    @Test
    fun `scroll actions are the strongest evidence`() {
        val wide = Bounds(0, 0, 1080, 300)
        assertEquals(Axis.VERTICAL, axisOf(node(0, wide, className = "HorizontalScrollView").copy(canScrollDown = true)))
        assertEquals(Axis.HORIZONTAL, axisOf(node(0, screen, className = "android.widget.ListView").copy(canScrollRight = true)))
    }

    @Test
    fun `then the number of rows and columns`() {
        assertEquals(Axis.HORIZONTAL, axisOf(node(0, screen).copy(rows = 1, columns = 40)))
        assertEquals(Axis.VERTICAL, axisOf(node(0, Bounds(0, 0, 1080, 300)).copy(rows = 40, columns = 1)))
        assertEquals(Axis.VERTICAL, axisOf(node(0, Bounds(0, 0, 1080, 300)).copy(rows = -1, columns = 1)))
    }

    @Test
    fun `then the name of the class`() {
        val wide = Bounds(0, 0, 1080, 300)
        for (name in listOf("ScrollView", "ListView", "WebView", "NestedScrollView")) {
            assertEquals(Axis.VERTICAL, axisOf(node(0, wide, className = "android.widget.$name")), name)
        }
        for (name in listOf("HorizontalScrollView", "ViewPager", "HorizontalGridView")) {
            assertEquals(Axis.HORIZONTAL, axisOf(node(0, screen, className = "android.widget.$name")), name)
        }
    }

    @Test
    fun `and in the end the shape`() {
        assertEquals(Axis.HORIZONTAL, axisOf(node(0, Bounds(0, 0, 1080, 400))))
        assertEquals(Axis.VERTICAL, axisOf(node(0, Bounds(0, 0, 1080, 1200))))
    }

    @Test
    fun `a grid that scrolls both ways is judged by its shape`() {
        val both = node(0, screen).copy(canScrollUp = true, canScrollLeft = true, rows = 20, columns = 20)
        assertEquals(Axis.VERTICAL, axisOf(both))
    }

    // endregion

    @Test
    fun `knows when the top is reached`() {
        assertFalse(node(0).canGoUp)
        assertTrue(node(0).copy(canScrollBackward = true).canGoUp)
        assertTrue(node(0).copy(canScrollUp = true).canGoUp)
    }
}
