package app.isle.overlay

import androidx.compose.ui.geometry.Rect
import app.isle.overlay.scene.Camera
import app.isle.overlay.scene.CameraSide
import app.isle.overlay.scene.Frame
import app.isle.overlay.scene.IslandAnchor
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

    private const val MARGIN_X = 14f
    private const val MARGIN_Y = 4f
    private const val EDGE = 4f
    private const val PILL_WIDTH = 68f
    private const val PILL_MIN_HEIGHT = 20f
    private const val PILL_MAX_HEIGHT = 28f

    fun resolve(facts: DisplayFacts, placement: Placement = Placement()): IslandAnchor {
        val px = facts.scale.unit
        val bar = if (facts.statusBarHeight > 0) facts.statusBarHeight.toFloat() else 24f * facts.density
        val hole = facts.topCutout?.takeIf { it.width > 0f && it.height > 0f }

        val wide = placement.width * px
        val tall = placement.height * px
        val idleWidth: Float
        val idleHeight: Float
        val idleTop: Float
        var centerX: Float
        if (hole != null) {
            idleWidth = (hole.width + 2 * MARGIN_X * px + wide).coerceAtLeast(hole.width)
            val top = (hole.top - MARGIN_Y * px).coerceAtLeast(0f)
            idleHeight = (hole.bottom + MARGIN_Y * px - top + tall).coerceAtLeast(12f * px)
            idleTop = top - tall / 2f
            centerX = hole.center.x
        } else {
            idleWidth = (PILL_WIDTH * px + wide).coerceAtLeast(24f * px)
            // A large island must not make the pill taller than a low status bar.
            val lowest = minOf(PILL_MIN_HEIGHT * px, maxOf(PILL_MIN_HEIGHT * facts.density, bar * 0.72f))
            idleHeight = ((bar * 0.72f).coerceIn(lowest, PILL_MAX_HEIGHT * px) + tall)
                .coerceAtLeast(12f * px)
            idleTop = if (facts.isSideways) 6f * px else (bar - idleHeight) / 2f
            centerX = facts.width / 2f
        }

        // A camera in the very corner still gets a pill that is fully on screen.
        val reach = idleWidth / 2f + EDGE * px
        val holeCenter = centerX + placement.x * px
        centerX = holeCenter.coerceIn(reach.coerceAtMost(facts.width / 2f), (facts.width - reach).coerceAtLeast(facts.width / 2f))
        val top = (idleTop + placement.y * px).coerceIn(0f, facts.height / 3f)

        val shiftY = top - idleTop
        val camera = if (hole == null) {
            Camera(CameraSide.NONE, 0f, top, 0f, top + idleHeight)
        } else {
            val left = holeCenter - hole.width / 2f - centerX
            Camera(
                side = sideOf(holeCenter, facts.width),
                left = left,
                top = hole.top + shiftY,
                right = left + hole.width,
                bottom = hole.bottom + shiftY,
            )
        }
        return IslandAnchor(
            centerX = centerX,
            idle = Frame(0f, top, idleWidth, idleHeight, idleHeight / 2f),
            camera = camera,
            screenWidth = facts.width.toFloat(),
            screenHeight = facts.height.toFloat(),
            statusBarHeight = bar,
            showIdle = !facts.isSideways,
        )
    }

    private fun sideOf(centerX: Float, screenWidth: Int): CameraSide {
        val offset = centerX - screenWidth / 2f
        return when {
            abs(offset) < screenWidth * 0.1f -> CameraSide.CENTER
            offset < 0f -> CameraSide.START
            else -> CameraSide.END
        }
    }
}
