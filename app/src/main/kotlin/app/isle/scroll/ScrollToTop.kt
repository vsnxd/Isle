package app.isle.scroll

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction
import android.view.accessibility.AccessibilityWindowInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume

/**
 * Scrolls whatever is in front to its top, the way a tap on the iPhone's status bar does.
 *
 * Looks only at the structure of the window: which nodes scroll, where they are and how far they can
 * go. It never reads what is written in them. Everything runs off the main thread, since each question
 * is a call into the other app.
 *
 * Cancelling the coroutine stops it before the next step.
 */
internal class ScrollToTop(private val service: AccessibilityService) {

    enum class Outcome { SCROLLED, ALREADY_AT_TOP, NOTHING_TO_SCROLL, INTERRUPTED, TIMED_OUT }

    /** True while a finger movement of our own is on its way, which must not count as the user's. */
    @Volatile
    var isFlicking = false
        private set

    /** How often the last resort was needed since the service started. */
    @Volatile
    var flicks = 0
        private set

    /**
     * @param tapX where the status bar was tapped, to pick a side in split screen.
     * @param onFound called on the main thread as soon as there is something to scroll.
     */
    suspend fun run(tapX: Int?, onFound: () -> Unit): Outcome = withContext(Dispatchers.Default) {
        val window = targetWindow(tapX)
        val root = window?.root ?: service.rootInActiveWindow ?: return@withContext Outcome.NOTHING_TO_SCROLL
        var look = search(root)
        var chain = look.select()
        // Browsers only describe a page once somebody asks for it. The first question starts that,
        // so the answer to a later one is what counts.
        var retries = WEB_RETRIES
        while (chain.isEmpty() && look.sawWebContent && retries-- > 0) {
            delay(WEB_RETRY_MS)
            if (!root.refresh()) break
            look = search(root)
            chain = look.select()
        }
        if (chain.isEmpty()) return@withContext Outcome.NOTHING_TO_SCROLL
        val found = look.found
        withContext(Dispatchers.Main) { onFound() }
        if (chain.none { it.canGoUp }) return@withContext Outcome.ALREADY_AT_TOP

        val deadline = SystemClock.uptimeMillis() + LIMIT_MS
        var result = Outcome.ALREADY_AT_TOP
        for (step in chain) {
            val outcome = bringToTop(found.first { it.candidate.index == step.index }, deadline)
            if (outcome == Outcome.INTERRUPTED || outcome == Outcome.TIMED_OUT) return@withContext outcome
            if (outcome == Outcome.SCROLLED) result = outcome
        }
        result
    }

    // region Search

    private class Found(val node: AccessibilityNodeInfo, val candidate: ScrollCandidate, val isPage: Boolean)

    private class Look(val found: List<Found>, val sawWebContent: Boolean, private val minArea: Long) {
        fun select(): List<ScrollCandidate> = ScrollTargetSelector.select(found.map { it.candidate }, minArea)
    }

    private class Visit(val node: AccessibilityNodeInfo, val scrollParent: Int?, val clip: Bounds, val onPage: Boolean)

    /** The active app window, or the one under the finger when two share the screen side by side. */
    private fun targetWindow(tapX: Int?): AccessibilityWindowInfo? {
        val windows = service.windows.filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
        val active = windows.firstOrNull { it.isActive } ?: windows.firstOrNull { it.isFocused } ?: windows.firstOrNull()
        if (tapX == null || active == null || active.spans(tapX)) return active
        return windows.firstOrNull { it.spans(tapX) } ?: active
    }

    private fun AccessibilityWindowInfo.spans(x: Int): Boolean {
        val bounds = Rect()
        getBoundsInScreen(bounds)
        return x in bounds.left until bounds.right
    }

    /** Breadth first, skipping everything too small to hold a list worth scrolling. */
    private suspend fun search(root: AccessibilityNodeInfo): Look {
        val found = ArrayList<Found>()
        var sawWebContent = false
        val screen = root.bounds()
        val smallest = screen.area / MIN_AREA_SHARE
        val queue = ArrayDeque<Visit>()
        queue += Visit(root, null, screen, onPage = false)
        val deadline = SystemClock.uptimeMillis() + SEARCH_LIMIT_MS
        var visited = 0
        while (queue.isNotEmpty() && visited < MAX_NODES && SystemClock.uptimeMillis() < deadline) {
            currentCoroutineContext().ensureActive()
            val visit = queue.removeFirst()
            val node = visit.node
            visited++
            if (!node.isVisibleToUser) continue
            val visible = node.bounds().intersect(visit.clip)
            if (visible.area < smallest) continue

            val onPage = visit.onPage || node.className == WEB_VIEW
            if (onPage) sawWebContent = true

            var scrollParent = visit.scrollParent
            if (node.isScrollable) {
                val index = found.size
                found += Found(node, node.toCandidate(index, scrollParent, visible), onPage)
                scrollParent = index
            }
            for (child in 0 until node.childCount) {
                node.getChild(child)?.let { queue += Visit(it, scrollParent, visible, onPage) }
            }
        }
        return Look(found, sawWebContent, smallest)
    }

    private fun AccessibilityNodeInfo.toCandidate(index: Int, parent: Int?, visible: Bounds) = ScrollCandidate(
        index = index,
        parent = parent,
        bounds = visible,
        className = className?.toString().orEmpty(),
        canScrollBackward = has(AccessibilityAction.ACTION_SCROLL_BACKWARD),
        canScrollForward = has(AccessibilityAction.ACTION_SCROLL_FORWARD),
        canScrollUp = has(AccessibilityAction.ACTION_SCROLL_UP),
        canScrollDown = has(AccessibilityAction.ACTION_SCROLL_DOWN),
        canScrollLeft = has(AccessibilityAction.ACTION_SCROLL_LEFT),
        canScrollRight = has(AccessibilityAction.ACTION_SCROLL_RIGHT),
        canScrollToPosition = has(AccessibilityAction.ACTION_SCROLL_TO_POSITION),
        rows = collectionInfo?.rowCount,
        columns = collectionInfo?.columnCount,
        hasRange = rangeInfo != null,
    )

    // endregion

    // region Scrolling

    private suspend fun bringToTop(target: Found, deadline: Long): Outcome {
        val node = target.node
        if (!node.canGoUp()) return Outcome.ALREADY_AT_TOP

        if (target.candidate.canScrollToPosition) {
            jumpToFirstRow(node, deadline)?.let { return it }
        }
        if (target.isPage) showTopOfPage(node, deadline)?.let { return it }
        stepBack(node, deadline)?.let { return it }
        return flickBack(node, target.candidate.bounds, deadline)
    }

    /** Null when the app ignored the request and something else has to be tried. */
    private suspend fun jumpToFirstRow(node: AccessibilityNodeInfo, deadline: Long): Outcome? {
        val row = node.topRow() ?: return null
        val arguments = Bundle().apply {
            putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_ROW_INT, row)
            putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_COLUMN_INT, 0)
        }
        if (!node.performAction(AccessibilityAction.ACTION_SCROLL_TO_POSITION.id, arguments)) return null
        // Some lists jump and some glide. Wait for as long as it keeps moving.
        return follow(node, deadline)
    }

    /**
     * Normally row 0. Chats often fill their list from the bottom up, and there the top of the list is
     * its last row. Null when that one is not known.
     */
    private fun AccessibilityNodeInfo.topRow(): Int? {
        val rows = (0 until minOf(childCount, SIGNATURE_CHILDREN)).mapNotNull { index ->
            val child = getChild(index) ?: return@mapNotNull null
            child.collectionItemInfo?.let { it.rowIndex to child.screenRect().top }
        }
        val first = rows.minByOrNull { it.first } ?: return 0
        val last = rows.maxBy { it.first }
        if (first.second <= last.second) return 0
        return collectionInfo?.rowCount?.takeIf { it > 0 }?.minus(1)
    }

    /**
     * A web page moves by only a third of a screen per request, which takes too long on an article. But
     * every part of a page can be asked to come into view, so this asks the part that is highest up.
     *
     * @return null when that did not reach the top.
     */
    private suspend fun showTopOfPage(page: AccessibilityNodeInfo, deadline: Long): Outcome? {
        val part = page.highestPart() ?: return null
        if (!part.performAction(AccessibilityAction.ACTION_SHOW_ON_SCREEN.id)) return null
        return follow(page, deadline)
    }

    /** Looks inside anything too tall to be brought into view as a whole. Fixed headers never win. */
    private fun AccessibilityNodeInfo.highestPart(): AccessibilityNodeInfo? {
        val tall = bounds().height / 2
        var part: AccessibilityNodeInfo? = null
        repeat(PAGE_DEPTH) {
            val parent = part ?: this
            part = (0 until minOf(parent.childCount, PAGE_CHILDREN))
                .mapNotNull { parent.getChild(it) }
                .filter { it.refresh() && it.pageBottom() > it.pageTop() }
                .minByOrNull { it.pageTop() }
                ?: return part
            if (part.pageHeight() <= tall) return part
        }
        return part
    }

    private suspend fun stepBack(node: AccessibilityNodeInfo, deadline: Long): Outcome? {
        if (node.scrollsByAmount()) {
            // Newer lists understand "as far as it goes".
            val allTheWay = Bundle().apply {
                putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_SCROLL_AMOUNT_FLOAT, Float.POSITIVE_INFINITY)
            }
            if (node.performAction(AccessibilityAction.ACTION_SCROLL_BACKWARD.id, allTheWay)) {
                follow(node, deadline)?.let { return it }
            }
        }
        var before = node.layoutSignature()
        var moved = false
        var idle = 0
        while (idle < PATIENCE) {
            if (SystemClock.uptimeMillis() > deadline) return Outcome.TIMED_OUT
            val accepted = node.scrollUpOnePage()
            // Asking again before the last page has settled is what makes this one fluent movement.
            delay(PACE_MS)
            if (!node.refresh() || !node.canGoUp()) return Outcome.SCROLLED
            val after = node.layoutSignature()
            if (after != before) {
                moved = true
                idle = 0
            } else {
                idle++
                if (!accepted) break
            }
            before = after
        }
        return if (moved) Outcome.SCROLLED else null
    }

    /**
     * Waits while [node] moves by itself.
     * @return null when it came to rest without having reached the top.
     */
    private suspend fun follow(node: AccessibilityNodeInfo, deadline: Long): Outcome? {
        var before = node.layoutSignature()
        var idle = 0
        while (idle < PATIENCE) {
            if (SystemClock.uptimeMillis() > deadline) return Outcome.TIMED_OUT
            delay(PACE_MS)
            if (!node.refresh() || !node.canGoUp()) return Outcome.SCROLLED
            val after = node.layoutSignature()
            idle = if (after == before) idle + 1 else 0
            before = after
        }
        return null
    }

    /**
     * Last resort for containers that say they scroll but ignore every request.
     *
     * Each flick is short enough that at the top it cannot pull far enough to refresh, and the first
     * one that changes nothing is the last.
     */
    private suspend fun flickBack(node: AccessibilityNodeInfo, area: Bounds, deadline: Long): Outcome {
        val travel = minOf(FLICK_DP * service.resources.displayMetrics.density, area.height * 0.4f)
        val x = (area.left + area.right) / 2f
        val y = area.top + area.height * 0.3f
        val path = Path().apply {
            moveTo(x, y)
            lineTo(x, y + travel)
        }
        var moved = false
        var before = node.layoutSignature()
        while (SystemClock.uptimeMillis() < deadline) {
            if (!flick(path)) return Outcome.INTERRUPTED
            delay(FLICK_REST_MS)
            if (!node.refresh()) return Outcome.SCROLLED
            val after = node.layoutSignature()
            if (after == before) return if (moved) Outcome.SCROLLED else Outcome.ALREADY_AT_TOP
            moved = true
            if (!node.canGoUp()) return Outcome.SCROLLED
            before = after
        }
        return Outcome.TIMED_OUT
    }

    /** @return false when a real finger got in the way. */
    private suspend fun flick(path: Path): Boolean {
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0L, FLICK_MS))
            .build()
        isFlicking = true
        flicks++
        try {
            return suspendCancellableCoroutine { continuation ->
                val callback = object : AccessibilityService.GestureResultCallback() {
                    override fun onCompleted(description: GestureDescription?) = finish(true)
                    override fun onCancelled(description: GestureDescription?) = finish(false)
                    private fun finish(completed: Boolean) {
                        if (continuation.isActive) continuation.resume(completed)
                    }
                }
                if (!service.dispatchGesture(gesture, callback, null)) continuation.resume(false)
            }
        } finally {
            isFlicking = false
        }
    }

    // endregion

    // region Nodes

    private fun AccessibilityNodeInfo.has(action: AccessibilityAction): Boolean = action in actionList

    private fun AccessibilityNodeInfo.canGoUp(): Boolean =
        has(AccessibilityAction.ACTION_SCROLL_BACKWARD) || has(AccessibilityAction.ACTION_SCROLL_UP)

    private fun AccessibilityNodeInfo.scrollUpOnePage(): Boolean {
        val action =
            if (has(AccessibilityAction.ACTION_SCROLL_BACKWARD)) AccessibilityAction.ACTION_SCROLL_BACKWARD
            else AccessibilityAction.ACTION_SCROLL_UP
        return performAction(action.id)
    }

    private fun AccessibilityNodeInfo.scrollsByAmount(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM &&
            isGranularScrollingSupported &&
            has(AccessibilityAction.ACTION_SCROLL_BACKWARD)

    private fun AccessibilityNodeInfo.bounds(): Bounds =
        screenRect().let { Bounds(it.left, it.top, it.right, it.bottom) }

    /**
     * On a web page, everything out of sight has empty bounds. Where it really is, is in the extras.
     * Everywhere else this is simply the position on the screen.
     */
    private fun AccessibilityNodeInfo.pageTop(rect: Rect = screenRect()): Int = extras.getInt(PAGE_TOP, rect.top)

    private fun AccessibilityNodeInfo.pageBottom(rect: Rect = screenRect()): Int = extras.getInt(PAGE_BOTTOM, rect.bottom)

    private fun AccessibilityNodeInfo.pageHeight(): Int = screenRect().let { pageBottom(it) - pageTop(it) }

    private fun AccessibilityNodeInfo.screenRect(): Rect = Rect().also(::getBoundsInScreen)

    /** Changes whenever the container moves. Made of positions and row numbers, never of text. */
    private fun AccessibilityNodeInfo.layoutSignature(): Int {
        var hash = childCount
        val rect = Rect()
        for (index in 0 until minOf(childCount, SIGNATURE_CHILDREN)) {
            val child = getChild(index) ?: continue
            // Browsers only announce changes a service has subscribed to, so what the system remembers
            // about a page can be out of date. Asking again is the only way to be sure.
            if (!child.refresh()) continue
            child.getBoundsInScreen(rect)
            hash = 31 * hash + child.pageTop(rect)
            hash = 31 * hash + rect.height()
            hash = 31 * hash + (child.collectionItemInfo?.rowIndex ?: -1)
        }
        return hash
    }

    // endregion

    private companion object {
        /** From the specification: never keep the screen moving for longer than this. */
        const val LIMIT_MS = 3_000L
        const val SEARCH_LIMIT_MS = 600L
        const val MAX_NODES = 1_200
        const val MIN_AREA_SHARE = 12L
        const val WEB_VIEW = "android.webkit.WebView"
        const val WEB_RETRIES = 5
        const val WEB_RETRY_MS = 160L

        /** Set by Chromium, and with it by Chrome and every WebView. */
        const val PAGE_TOP = "AccessibilityNodeInfo.unclippedTop"
        const val PAGE_BOTTOM = "AccessibilityNodeInfo.unclippedBottom"
        const val PAGE_DEPTH = 10
        const val PAGE_CHILDREN = 12
        const val PACE_MS = 90L
        const val PATIENCE = 3
        const val SIGNATURE_CHILDREN = 6

        /** Pull to refresh needs about 130 dp of finger travel. */
        const val FLICK_DP = 90f
        const val FLICK_MS = 45L
        const val FLICK_REST_MS = 220L
    }
}
