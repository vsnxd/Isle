package app.isle.overlay.content

import android.os.SystemClock
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import app.isle.R
import app.isle.core.Playhead
import app.isle.core.formatClock
import app.isle.design.IslandType
import kotlinx.coroutines.delay
import kotlin.math.abs

private const val SPOKEN_STEP_MS = 10_000L

/** Longer than any player on the device should need for a jump. */
private const val JUMP_PATIENCE_MS = 1_200L

/** A position this close to the old one means that the player has not moved yet. */
private const val STALE_MS = 1_500L

/** A jump the player has been asked for. It takes a moment, and until then the player reports the old place. */
private class Jump(val from: Playhead, val patienceUntil: Long) {
    fun isPending(reported: Playhead, now: Long): Boolean =
        now < patienceUntil && abs(reported.positionAt(now) - from.positionAt(now)) < STALE_MS
}

/** Playback position with rolling times. Thickens under the finger and follows it one to one. */
@Composable
fun SeekBar(
    playhead: Playhead,
    playing: Boolean,
    canSeek: Boolean,
    color: Color,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    var fraction by remember { mutableFloatStateOf(playhead.fractionAt(SystemClock.elapsedRealtime())) }
    // Every change is an event for TalkBack, which would count along with the music. This one follows slowly.
    var spokenFraction by remember { mutableFloatStateOf(fraction) }
    var scrubbing by remember { mutableStateOf(false) }
    var jump by remember { mutableStateOf<Jump?>(null) }
    var widthPx by remember { mutableIntStateOf(0) }
    val environment by rememberUpdatedState(LocalIslandEnvironment.current)
    val seek by rememberUpdatedState(onSeek)
    val reported by rememberUpdatedState(playhead)
    val duration = playhead.durationMs

    fun jumpTo(goal: Float) {
        fraction = goal
        jump = Jump(reported, SystemClock.elapsedRealtime() + JUMP_PATIENCE_MS)
        seek((goal * reported.durationMs).toLong())
    }

    LaunchedEffect(playhead, playing, scrubbing, jump, widthPx) {
        if (scrubbing) return@LaunchedEffect
        // Stays where the finger let go, instead of springing back until the player has caught up.
        jump?.let { asked ->
            val now = SystemClock.elapsedRealtime()
            if (asked.isPending(playhead, now)) delay(asked.patienceUntil - now)
            jump = null
        }
        // One step per half pixel is all the eye can see. A three-minute song needs about 3 per second.
        val step = if (widthPx > 0) (playhead.durationMs / (widthPx * 2L)).coerceIn(60L, 500L) else 500L
        var spokenAt = 0L
        while (true) {
            // Waits here while nobody can see it.
            withFrameNanos { }
            val now = SystemClock.elapsedRealtime()
            fraction = playhead.fractionAt(now)
            if (now - spokenAt >= SPOKEN_STEP_MS) {
                spokenFraction = fraction
                spokenAt = now
            }
            if (!playing) break
            delay(step)
        }
    }

    val thickness by animateFloatAsState(
        targetValue = if (scrubbing) 14f else 7f,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "seekThickness",
    )
    val description = stringResource(R.string.seek_bar)
    val spokenPosition = stringResource(
        R.string.spoken_position,
        spokenDuration((spokenFraction * duration).toLong() / 1000),
        spokenDuration(duration / 1000),
    )
    val position = (fraction * duration).toLong()

    Column(
        // Bar and times are one target, which makes it large enough for any finger.
        modifier
            .onSizeChanged { widthPx = it.width }
            .semantics {
                contentDescription = description
                stateDescription = spokenPosition
                progressBarRangeInfo = ProgressBarRangeInfo(spokenFraction, 0f..1f)
                if (canSeek) setProgress { value ->
                    // TalkBack takes its steps from the position it was told, not from where the music is by now.
                    jumpTo((fraction + value - spokenFraction).coerceIn(0f, 1f))
                    true
                }
            }
            .pointerInput(canSeek) {
                if (!canSeek) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown()
                    // Only a sideways drag scrubs, so swiping the card closed still works here.
                    environment.claimSideways()
                    val start = awaitHorizontalTouchSlopOrCancellation(down.id) { change, _ -> change.consume() }
                        ?: return@awaitEachGesture
                    scrubbing = true
                    environment.tick()
                    val finished = horizontalDrag(start.id) { change ->
                        fraction = (fraction + change.positionChange().x / size.width).coerceIn(0f, 1f)
                        change.consume()
                    }
                    if (finished) jumpTo(fraction)
                    scrubbing = false
                }
            }
            .padding(top = 8.dp),
    ) {
        Canvas(Modifier.fillMaxWidth().height(28.dp)) {
            val bar = thickness.dp.toPx()
            val top = (size.height - bar) / 2f
            val radius = CornerRadius(bar / 2f)
            drawRoundRect(IslandColors.Faint, Offset(0f, top), Size(size.width, bar), radius)
            val filled = (size.width * fraction).coerceAtLeast(bar)
            drawRoundRect(color, Offset(0f, top), Size(filled, bar), radius)
        }
        Row(Modifier.fillMaxWidth().clearAndSetSemantics { }, Arrangement.SpaceBetween) {
            RollingText(formatClock(position / 1000), IslandType.Label, IslandColors.Muted)
            RollingText(
                "-" + formatClock((duration - position).coerceAtLeast(0L) / 1000),
                IslandType.Label,
                IslandColors.Muted,
                falling = true,
            )
        }
    }
}
