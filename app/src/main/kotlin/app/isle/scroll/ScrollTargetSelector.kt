package app.isle.scroll

/** Screen rectangle in whole pixels. */
data class Bounds(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width: Int get() = (right - left).coerceAtLeast(0)
    val height: Int get() = (bottom - top).coerceAtLeast(0)
    val area: Long get() = width.toLong() * height

    fun intersect(other: Bounds) = Bounds(
        maxOf(left, other.left), maxOf(top, other.top), minOf(right, other.right), minOf(bottom, other.bottom),
    )
}

/** What a scrollable node says about itself, detached from Android so the choice can be tested. */
data class ScrollCandidate(
    /** Position in the traversal. A parent always comes before its children. */
    val index: Int,
    /** The nearest scrollable ancestor, or null. */
    val parent: Int? = null,
    /** The part that is actually on screen. */
    val bounds: Bounds,
    val className: String = "",
    val canScrollBackward: Boolean = false,
    val canScrollForward: Boolean = false,
    val canScrollUp: Boolean = false,
    val canScrollDown: Boolean = false,
    val canScrollLeft: Boolean = false,
    val canScrollRight: Boolean = false,
    val canScrollToPosition: Boolean = false,
    /** From the collection info. Null when the app gave none, -1 when it does not know. */
    val rows: Int? = null,
    val columns: Int? = null,
    /** Sliders and progress bars answer to scroll actions as well. */
    val hasRange: Boolean = false,
) {
    /** False once the top has been reached. */
    val canGoUp: Boolean get() = canScrollBackward || canScrollUp
}

/** Finds what "scroll to top" should scroll. */
object ScrollTargetSelector {

    enum class Axis { VERTICAL, HORIZONTAL }

    /**
     * The largest vertical container, followed by the containers around it, inner to outer.
     *
     * The outer ones matter when a list sits inside a scrolling page: once the list is at its top,
     * the page has to follow. Empty when nothing on screen scrolls vertically.
     */
    fun select(candidates: List<ScrollCandidate>, minArea: Long = 0L): List<ScrollCandidate> {
        val vertical = candidates.filter { !it.hasRange && it.bounds.area > minArea && axisOf(it) == Axis.VERTICAL }
        val target = vertical.maxWithOrNull(
            compareBy<ScrollCandidate> { it.bounds.area }
                // Same size: the one that still has somewhere to go, then the innermost.
                .thenBy { it.canGoUp }
                .thenBy { it.index },
        ) ?: return emptyList()

        val byIndex = vertical.associateBy { it.index }
        val parents = candidates.associate { it.index to it.parent }
        return buildList {
            add(target)
            var next = target.parent
            while (next != null) {
                byIndex[next]?.let(::add)
                next = parents[next]
            }
        }
    }

    /** Best guess at the scroll direction, strongest evidence first. */
    fun axisOf(node: ScrollCandidate): Axis {
        val sideways = node.canScrollLeft || node.canScrollRight
        val upright = node.canScrollUp || node.canScrollDown
        if (upright != sideways) return if (upright) Axis.VERTICAL else Axis.HORIZONTAL

        val rows = node.rows
        val columns = node.columns
        if (rows != null && columns != null) {
            // Lists report 1 for the axis they do not scroll along.
            if (rows == 1 && columns != 1) return Axis.HORIZONTAL
            if (columns == 1 && rows != 1) return Axis.VERTICAL
        }

        val name = node.className.substringAfterLast('.')
        if (HorizontalNames.any { name.contains(it) }) return Axis.HORIZONTAL
        if (name in VerticalNames) return Axis.VERTICAL

        // A low, wide band without any other hint is a carousel.
        return if (node.bounds.height < node.bounds.width * CAROUSEL_RATIO) Axis.HORIZONTAL else Axis.VERTICAL
    }

    private const val CAROUSEL_RATIO = 0.45f
    private val HorizontalNames = listOf("Horizontal", "ViewPager", "TabLayout", "Gallery")
    private val VerticalNames = setOf("ScrollView", "NestedScrollView", "ListView", "ExpandableListView", "WebView")
}
