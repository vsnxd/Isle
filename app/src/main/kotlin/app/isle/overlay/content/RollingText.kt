package app.isle.overlay.content

import android.os.SystemClock
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.material3.MaterialTheme
import app.isle.R
import app.isle.core.LiveClock
import app.isle.core.formatClock
import kotlinx.coroutines.delay

/**
 * Text whose digits roll like the wheels of a counter when they change.
 *
 * Wheels are matched from the right, so "9:59" growing into "10:00" keeps its seconds in place. Only
 * a wheel that changed animates, and only for as long as it is moving.
 */
@Composable
fun RollingText(
    text: String,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
    /** Digits fall from above instead of rising from below. */
    falling: Boolean = false,
    /** What TalkBack says instead of [text]. */
    spoken: String = text,
) {
    val measurer = rememberTextMeasurer(cacheSize = 12)
    val density = LocalDensity.current
    val digits = remember(style, density) { List(10) { measurer.measure(it.toString(), style, density = density) } }

    Row(modifier.clearAndSetSemantics { contentDescription = spoken }) {
        text.forEachIndexed { index, char ->
            key(text.length - index) {
                if (char.isAsciiDigit()) DigitWheel(char - '0', digits, color, falling)
                else Text(char.toString(), style = style, color = color, softWrap = false, maxLines = 1)
            }
        }
    }
}

private fun Char.isAsciiDigit() = this in '0'..'9'

@Stable
private class Wheel(start: Int) {
    var shown by mutableIntStateOf(start)
    var leaving by mutableIntStateOf(start)
    val turn = Animatable(1f)
}

@Composable
private fun DigitWheel(digit: Int, digits: List<TextLayoutResult>, color: Color, falling: Boolean) {
    val wheel = remember { Wheel(digit) }
    val reduced = LocalIslandEnvironment.current.reducedMotion
    val spec = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()

    LaunchedEffect(digit) {
        if (digit == wheel.shown) return@LaunchedEffect
        wheel.leaving = wheel.shown
        wheel.shown = digit
        if (reduced) {
            wheel.turn.snapTo(1f)
        } else {
            wheel.turn.snapTo(0f)
            wheel.turn.animateTo(1f, spec)
        }
    }

    val width = digits.maxOf { it.size.width }
    val height = digits[0].size.height
    val size = with(LocalDensity.current) { Modifier.size(width.toDp(), height.toDp()) }
    Canvas(size.clipToBounds()) {
        val turn = wheel.turn.value
        val direction = if (falling) -1f else 1f
        fun draw(value: Int, offset: Float, alpha: Float) {
            if (alpha <= 0f) return
            val glyph = digits[value]
            drawText(
                glyph,
                color = color,
                topLeft = Offset((width - glyph.size.width) / 2f, offset * height * direction),
                alpha = alpha.coerceIn(0f, 1f),
            )
        }
        if (turn < 1f) draw(wheel.leaving, offset = -turn * 0.8f, alpha = 1f - turn * 1.4f)
        draw(wheel.shown, offset = (1f - turn) * 0.8f, alpha = turn * 1.4f)
    }
}

@Composable
fun RollingClock(clock: LiveClock, style: TextStyle, color: Color, modifier: Modifier = Modifier) {
    val seconds = rememberSeconds(clock)
    RollingText(
        formatClock(seconds), style, color, modifier,
        falling = clock.countsDown,
        spoken = spokenClock(clock, seconds),
    )
}

/** Whole seconds on [clock]. Wakes up once per second while it runs, and sleeps in between. */
@Composable
internal fun rememberSeconds(clock: LiveClock): Long {
    var seconds by remember(clock) { mutableLongStateOf(clock.secondsAt(SystemClock.elapsedRealtime())) }
    LaunchedEffect(clock) {
        while (clock.isRunning) {
            // Waits here while nobody can see it.
            withFrameNanos { }
            val now = SystemClock.elapsedRealtime()
            seconds = clock.secondsAt(now)
            if (clock.countsDown && clock.valueAt(now) == 0L) break
            delay(clock.millisToNextTick(now) + 4L)
        }
    }
    return seconds
}

@Composable
internal fun spokenClock(clock: LiveClock, seconds: Long): String {
    val duration = spokenDuration(seconds)
    return if (clock.countsDown) stringResource(R.string.spoken_left, duration) else duration
}

/** "1 minute 5 seconds". TalkBack would read "1:05" as a time of day. */
@Composable
internal fun spokenDuration(totalSeconds: Long): String {
    val total = totalSeconds.coerceAtLeast(0L).toInt()
    val hours = total / 3600
    val minutes = total % 3600 / 60
    val seconds = total % 60
    return buildList {
        if (hours > 0) add(pluralStringResource(R.plurals.spoken_hours, hours, hours))
        if (minutes > 0) add(pluralStringResource(R.plurals.spoken_minutes, minutes, minutes))
        if (seconds > 0 || total == 0) add(pluralStringResource(R.plurals.spoken_seconds, seconds, seconds))
    }.joinToString(" ")
}
