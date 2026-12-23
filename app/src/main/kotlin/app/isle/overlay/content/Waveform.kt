package app.isle.overlay.content

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.preferredFrameRate
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.sin

/**
 * Bars that dance while music plays and settle into dots when it stops.
 *
 * The movement is synthesised. Reacting to the real audio would need the microphone permission. It
 * runs at 30 frames per second, votes for a low display rate, and stops completely on pause.
 */
@Composable
fun Waveform(
    playing: Boolean,
    color: Color,
    modifier: Modifier = Modifier,
    width: Dp = 22.dp,
    height: Dp = 18.dp,
) {
    val reduced = LocalIslandEnvironment.current.reducedMotion
    val energy = remember { Animatable(if (playing) 1f else 0f) }
    var time by remember { mutableFloatStateOf(0f) }
    val spec = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()

    LaunchedEffect(playing) { energy.animateTo(if (playing) 1f else 0f, spec) }
    LaunchedEffect(playing, reduced) {
        while (playing && !reduced) {
            delay(FRAME_MS)
            // There are no frames while nobody can see this, so then the loop stands still.
            withFrameNanos { time += FRAME_MS / 1000f }
        }
    }

    Canvas(modifier.preferredFrameRate(30f).size(width, height)) {
        val gap = size.width * 0.09f
        val bar = (size.width - gap * (BARS - 1)) / BARS
        val level = energy.value.coerceIn(0f, 1.2f)
        for (index in 0 until BARS) {
            val swing = barLevel(index, time)
            val barHeight = (bar + (size.height - bar) * swing * level).coerceIn(bar, size.height)
            drawRoundRect(
                color = color,
                topLeft = Offset(index * (bar + gap), (size.height - barHeight) / 2f),
                size = Size(bar, barHeight),
                cornerRadius = CornerRadius(bar / 2f),
            )
        }
    }
}

private const val BARS = 5
private const val FRAME_MS = 33L
private val Tempo = floatArrayOf(1.9f, 2.7f, 2.2f, 3.1f, 1.6f)
private val Offsets = floatArrayOf(0f, 1.7f, 0.6f, 2.9f, 4.1f)

/** Two sines with unrelated periods per bar never visibly repeat. */
private fun barLevel(index: Int, time: Float): Float {
    val turn = 2f * PI.toFloat() * time
    val slow = sin(turn * Tempo[index] * 0.5f + Offsets[index])
    val fast = sin(turn * Tempo[index] * 1.13f + Offsets[index] * 2f)
    return (0.52f + 0.30f * slow + 0.18f * fast).coerceIn(0.08f, 1f)
}
