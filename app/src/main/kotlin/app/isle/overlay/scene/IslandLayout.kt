package app.isle.overlay.scene

import androidx.compose.runtime.Immutable
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Distances that define the island's proportions. */
object IslandDimens {
    val SidePadding: Dp = 7.dp
    val CameraGap: Dp = 6.dp
    val InnerGap: Dp = 8.dp
    val ScreenEdge: Dp = 8.dp
    val CardEdge: Dp = 10.dp
    val CardMaxWidth: Dp = 412.dp
    val CardCorner: Dp = 34.dp
    val CardPadding: Dp = 18.dp
    val BubbleGap: Dp = 8.dp
    val CardGap: Dp = 8.dp
    val MinCompactHeight: Dp = 30.dp
    val SidesHero: Dp = 24.dp
    val CardHero: Dp = 58.dp
    val MinTouch: Dp = 48.dp
}

/**
 * Turns "what to show" into frames.
 *
 * Pure arithmetic on an [IslandAnchor], so centre, corner and missing cameras can be tested without
 * a device.
 */
@Immutable
class IslandLayout(
    val anchor: IslandAnchor,
    density: Density,
    /** In pixels. See [app.isle.overlay.IslandScale]. */
    val minTouch: Float = with(density) { IslandDimens.MinTouch.toPx() },
) {

    private val sidePadding = with(density) { IslandDimens.SidePadding.toPx() }
    private val cameraGap = with(density) { IslandDimens.CameraGap.toPx() }
    private val innerGap = with(density) { IslandDimens.InnerGap.toPx() }
    private val screenEdge = with(density) { IslandDimens.ScreenEdge.toPx() }
    private val cardEdge = with(density) { IslandDimens.CardEdge.toPx() }
    private val cardMaxWidth = with(density) { IslandDimens.CardMaxWidth.toPx() }
    private val cardCorner = with(density) { IslandDimens.CardCorner.toPx() }
    private val minCompactHeight = with(density) { IslandDimens.MinCompactHeight.toPx() }
    private val bubbleGap = with(density) { IslandDimens.BubbleGap.toPx() }
    /** Between the pill and the card below it, and from one card to the next. */
    val cardGap = with(density) { IslandDimens.CardGap.toPx() }
    private val roomPerCard = with(density) { 190.dp.toPx() }
    private val bandClearance = with(density) { 2.dp.toPx() }
    private val topEdge = with(density) { 2.dp.toPx() }

    /** Enough for a clock such as "12:45". */
    private val minTrailWidth = with(density) { 44.dp.toPx() }

    private val camera = anchor.camera

    val idle: Frame get() = anchor.idle

    val compactHeight: Float = maxOf(anchor.idle.height, minCompactHeight)

    /** +1 when the bubble floats to the right of the pill, -1 when it has to go left. */
    val bubbleSide: Float = if (camera.side == CameraSide.END) -1f else 1f

    val bubbleDiameter: Float get() = compactHeight

    /** Space between pill and bubble once they have separated. */
    val restingBubbleGap: Float get() = bubbleGap

    /** Under a low status bar the pill has to grow downwards, or it would stick to the edge of the screen. */
    private val pillTop: Float get() = (idle.centerY - compactHeight / 2f).coerceAtLeast(minOf(idle.top, topEdge))

    /** Top of a card that hangs below the pill. */
    val hangingTop: Float get() = maxOf(pillTop + compactHeight, camera.bottom.takeIf { camera.side != CameraSide.NONE } ?: 0f) + cardGap

    /** How many cards fit on the display one below the other, for cards of the usual height. */
    val cardsThatFit: Int
        get() = ((anchor.screenHeight - hangingTop) / (roomPerCard + cardGap)).toInt().coerceIn(1, MAX_CARDS)

    val cardWidth: Float = minOf(anchor.screenWidth - 2 * cardEdge, cardMaxWidth)

    /** Height at the top of a card that the camera occupies, measured from the card's top edge. */
    val cameraBand: Float =
        if (camera.side == CameraSide.NONE) 0f
        else (camera.bottom + bandClearance - anchor.idle.top).coerceAtLeast(0f)

    /**
     * Pill with content of the given widths on the free sides of the camera.
     *
     * Around a camera in the middle both sides are equally long, whatever they hold, so that it always
     * sits in the centre of the pill.
     */
    fun sides(leadWidth: Float, trailWidth: Float): Frame {
        val left: Float
        val right: Float
        when (camera.side) {
            CameraSide.CENTER -> {
                val side = maxOf(leadWidth, trailWidth).coerceAtMost(roomBesideCamera(withBubble = false))
                left = camera.left - cameraGap - side - sidePadding
                right = camera.right + cameraGap + side + sidePadding
            }
            CameraSide.START -> {
                left = idle.left
                right = camera.right + cameraGap + leadWidth + innerGap + trailWidth + sidePadding
            }
            CameraSide.END -> {
                right = idle.right
                left = camera.left - cameraGap - trailWidth - innerGap - leadWidth - sidePadding
            }
            CameraSide.NONE -> {
                val width = 2 * sidePadding + leadWidth + innerGap + trailWidth
                left = -width / 2f
                right = width / 2f
            }
        }
        val clampedLeft = left.coerceAtLeast(anchor.screenLeft + screenEdge)
        val clampedRight = right.coerceAtMost(anchor.screenRight - screenEdge)
        return Frame.ofEdges(
            left = minOf(clampedLeft, idle.left),
            right = maxOf(clampedRight, idle.right),
            top = pillTop,
            height = compactHeight,
            corner = compactHeight / 2f,
        )
    }

    /** What fits on either side of a centred camera. The narrower one decides for both. */
    private fun roomBesideCamera(withBubble: Boolean): Float {
        val taken = cameraGap + sidePadding + screenEdge
        val left = camera.left - anchor.screenLeft - taken
        val right = anchor.screenRight - camera.right - taken - if (withBubble) bubbleDiameter + bubbleGap else 0f
        return minOf(left, right).coerceAtLeast(0f)
    }

    /** Widest leading content that still fits next to the camera. */
    fun maxLeadWidth(): Float = when (camera.side) {
        CameraSide.CENTER -> roomBesideCamera(withBubble = false)
        else -> anchor.screenWidth * 0.4f
    }.coerceAtLeast(0f)

    /** Widest trailing content that still leaves room for the bubble when there is one. */
    fun maxTrailWidth(withBubble: Boolean): Float {
        val reserved = if (withBubble) bubbleDiameter + bubbleGap else 0f
        return when (camera.side) {
            CameraSide.CENTER -> roomBesideCamera(withBubble)
            else -> anchor.screenWidth * 0.45f - reserved
        }.coerceAtLeast(0f)
    }

    /** False beside a wide notch, where a bubble would push out what the pill has to say. */
    val hasRoomForBubble: Boolean get() = maxTrailWidth(withBubble = true) >= minTrailWidth

    /** x of the leading content, measured from the frame's left edge. */
    fun leadOffset(): Float = when (camera.side) {
        CameraSide.START -> camera.right + cameraGap - idle.left
        else -> sidePadding
    }

    /** Distance from the trailing content's right edge to the frame's right edge. */
    fun trailInset(): Float = when (camera.side) {
        CameraSide.END -> idle.right - camera.left + cameraGap
        else -> sidePadding
    }

    /** Full-width card, centred on the screen rather than on a corner camera. */
    fun card(contentHeight: Float, top: Float = idle.top): Frame {
        val screenCenter = (anchor.screenLeft + anchor.screenRight) / 2f
        return Frame(
            centerX = screenCenter,
            top = top,
            width = cardWidth,
            height = contentHeight,
            corner = minOf(cardCorner, contentHeight / 2f),
        )
    }

    private companion object {
        /** More than this is a list, and Android has one of those already. */
        const val MAX_CARDS = 4
    }
}
