package app.isle.overlay.scene

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.preferredFrameRate
import androidx.compose.ui.unit.Constraints
import app.isle.core.IslandState
import app.isle.overlay.content.OutlineLook
import app.isle.settings.OutlineStyle
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt

/**
 * The outline around the camera while the island is empty.
 *
 * A layer of its own, so that a moving colour repaints a few dozen pixels and nothing else. It runs at 30
 * frames per second, and only while the island is empty and in sight.
 */
@Composable
internal fun OutlineRing(look: OutlineLook, controller: IslandSceneController, reduced: Boolean, modifier: (RingLayer) -> Modifier) {
    val anchor = controller.layout?.anchor ?: return
    val ring = anchor.ring
    if (ring <= 0f) return
    val runs = look.style.moves && !reduced && controller.state is IslandState.Idle
    var phase by remember(look.style) { mutableFloatStateOf(0f) }
    LaunchedEffect(runs, look.style, look.speed) {
        if (!runs) return@LaunchedEffect
        var last = withFrameNanos { it }
        while (true) {
            // A little less than a frame, so that the next one to come is the right one.
            delay(FRAME_MS - 8)
            // There are no frames while nobody can see this, so then it stands still and later goes on from there.
            withFrameNanos { now ->
                val passed = ((now - last) / 1_000_000f).coerceIn(0f, 100f)
                last = now
                phase = (phase + passed * look.speed / look.style.periodMs) % 1f
            }
        }
    }
    val size = Constraints.fixed(anchor.idle.width.roundToInt(), anchor.idle.height.roundToInt())
    Canvas(modifier(RingLayer(size, controller)).preferredFrameRate(30f).fillMaxSize()) {
        val inner = Size(this.size.width - ring, this.size.height - ring)
        drawRoundRect(
            look.style.brush(look.color, phase, center),
            Offset(ring / 2f, ring / 2f), inner, CornerRadius(inner.minDimension / 2f), style = Stroke(ring),
        )
    }
}

/** Where the ring belongs: around the camera, following a press or a nudge, but not the growing pill. */
internal class RingLayer(val constraints: Constraints, private val controller: IslandSceneController) {
    val place: RingPlace? get() = controller.ringPlace
}

internal class RingPlace(val center: Offset, val scaleX: Float, val scaleY: Float, val alpha: Float)

private val OutlineStyle.periodMs: Float
    get() = when (this) {
        OutlineStyle.SOLID, OutlineStyle.RAINBOW -> 4_000f
        OutlineStyle.PULSE -> 2_600f
        OutlineStyle.COMET -> 1_800f
    }

private fun OutlineStyle.brush(color: Color, phase: Float, center: Offset): Brush = when (this) {
    OutlineStyle.SOLID -> SolidColor(color)
    OutlineStyle.RAINBOW -> Brush.sweepGradient(
        List(STOPS + 1) { Color.hsv((it.toFloat() / STOPS - phase).mod(1f) * 360f, 0.72f, 1f) }, center,
    )
    OutlineStyle.PULSE -> SolidColor(lerp(Color.Black, color, 0.62f + 0.38f * cos(2f * PI.toFloat() * phase)))
    OutlineStyle.COMET -> Brush.sweepGradient(*comet(color, phase), center = center)
}

/** Brightest at [head], with a tail that fades into a faint ring. The stops travel along, so it moves without flicker. */
private fun comet(color: Color, head: Float): Array<Pair<Float, Color>> {
    fun at(behind: Float): Color {
        val near = 1f - behind
        return lerp(Color.Black, color, 0.16f + 0.84f * near * near * near)
    }
    val tail = (STOPS downTo 0).map { head - it.toFloat() / STOPS to at(it.toFloat() / STOPS) }
    val (before, after) = tail.partition { it.first < 0f }
    val seam = at(head)
    return (listOf(0f to seam) + after + before.map { it.first + 1f to it.second } + (1f to seam)).toTypedArray()
}

private const val FRAME_MS = 33L
private const val STOPS = 24
