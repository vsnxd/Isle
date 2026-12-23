package app.isle.overlay

import androidx.compose.ui.geometry.Rect
import app.isle.overlay.scene.Camera
import app.isle.overlay.scene.CameraSide
import app.isle.overlay.scene.Frame
import app.isle.overlay.scene.IslandAnchor
import app.isle.settings.Outline
import app.isle.settings.Placement
import kotlin.math.abs
import kotlin.math.roundToInt

/** The display in its current rotation. Pixels, except [density]. */
data class DisplayFacts(
    val width: Int,
    val height: Int,
    val density: Float,
    val statusBarHeight: Int,
    /** Tightest known bounds of the cutout at the top edge. Null when there is none. */
    val topCutout: Rect? = null,
    val scale: IslandScale = IslandScale.plain(density),
) {
    /**
     * A phone on its side: the camera is at the left or right, and the top belongs to the app.
     * Tablets and unfolded phones are wide too, but keep a status bar worth attaching to.
     */
    val isSideways: Boolean
        get() = topCutout == null && width > height && height / density < 600f

    /**
     * Names the physical display, whatever its rotation. A foldable has two of them.
     */
    val signature: String
        get() = "${minOf(width, height)}x${maxOf(width, height)}@${(density * 160).roundToInt()}"
}

/** Decides where the island lives. Pure arithmetic. */
object AnchorResolver {

    private const val MARGIN = 4f
    private const val EDGE = 4f
    private const val MIN_HEIGHT = 20f
    private const val MAX_HEIGHT = 28f
    private const val SMALLEST = 12f

    /** Notches and double cameras. A circle would either not cover them or be far too large. */
    private const val WIDE = 1.25f

    fun resolve(facts: DisplayFacts, placement: Placement = Placement(), outline: Outline = Outline()): IslandAnchor {
        val px = facts.scale.unit
        val bar = if (facts.statusBarHeight > 0) facts.statusBarHeight.toFloat() else 24f * facts.density
        val hole = facts.topCutout?.takeIf { it.width > 0f && it.height > 0f }?.let(::roundHole)
        val ring = if (outline.enabled) outline.thickness.coerceIn(Outline.MIN, Outline.MAX) * px else 0f
        // The outline lies on the edge of the circle and must not get closer to the camera than that.
        val extra = 2f * ring + placement.size * px

        val idleWidth: Float
        val idleHeight: Float
        val middle: Float
        if (hole != null) {
            // Close to the edge of the screen there is less room above. The circle stays around the camera.
            val across = if (hole.width > hole.height * WIDE) hole.height else maxOf(hole.width, hole.height)
            val snug = minOf(across + 2f * MARGIN * px, maxOf(2f * hole.center.y, across))
            idleHeight = (snug + extra).coerceAtLeast(SMALLEST * px)
            idleWidth = if (across == hole.height && hole.width > across) idleHeight + hole.width - across else idleHeight
            middle = hole.center.y
        } else {
            // A large island must not become taller than a low status bar.
            val lowest = minOf(MIN_HEIGHT * px, maxOf(MIN_HEIGHT * facts.density, bar * 0.72f))
            idleHeight = ((bar * 0.72f).coerceIn(lowest, MAX_HEIGHT * px) + extra).coerceAtLeast(SMALLEST * px)
            idleWidth = idleHeight
            middle = if (facts.isSideways) 6f * px + idleHeight / 2f else bar / 2f
        }
        val idleTop = middle - idleHeight / 2f

        // A camera in the very corner still gets an island that is fully on screen.
        val reach = idleWidth / 2f + EDGE * px
        val holeCenter = (hole?.center?.x ?: (facts.width / 2f)) + placement.x * px
        val centerX = holeCenter.coerceIn(reach.coerceAtMost(facts.width / 2f), (facts.width - reach).coerceAtLeast(facts.width / 2f))
        val top = (idleTop + placement.y * px).coerceIn(0f, facts.height / 3f)

        val idle = Frame(0f, top, idleWidth, idleHeight, idleHeight / 2f)
        val camera = if (hole == null) {
            Camera(CameraSide.NONE, 0f, top, 0f, top + idleHeight)
        } else {
            val shiftX = holeCenter - centerX
            val shiftY = placement.y * px
            // Content keeps clear of an outline that stays.
            val clear = if (outline.enabled && outline.always) (idleHeight - hole.height).coerceAtLeast(0f) / 2f else 0f
            Camera(
                side = sideOf(holeCenter, facts.width),
                left = shiftX - hole.width / 2f - clear,
                top = hole.top + shiftY - clear,
                right = shiftX + hole.width / 2f + clear,
                bottom = hole.bottom + shiftY + clear,
            )
        }
        return IslandAnchor(
            centerX = centerX,
            idle = idle,
            camera = camera,
            screenWidth = facts.width.toFloat(),
            screenHeight = facts.height.toFloat(),
            statusBarHeight = bar,
            showIdle = !facts.isSideways,
            ring = ring,
        )
    }

    /** Before Android 12 the reported area reaches from the hole up to the edge of the screen. */
    private fun roundHole(reported: Rect): Rect =
        if (reported.top <= 0f && reported.height > reported.width) reported.copy(top = reported.bottom - reported.width)
        else reported

    private fun sideOf(centerX: Float, screenWidth: Int): CameraSide {
        val offset = centerX - screenWidth / 2f
        return when {
            abs(offset) < screenWidth * 0.1f -> CameraSide.CENTER
            offset < 0f -> CameraSide.START
            else -> CameraSide.END
        }
    }
}
