package app.isle.overlay.content

import android.os.SystemClock
import androidx.annotation.DrawableRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.isle.R
import app.isle.core.ActivityContent
import app.isle.core.LiveActivity
import app.isle.core.LiveClock
import kotlinx.coroutines.delay

/**
 * Heroes are laid out at this size and scaled to wherever they are needed, which is what lets the
 * same picture travel between pill, bubble and card.
 */
val HeroBaseSize: Dp = 58.dp

private val TileShape = RoundedCornerShape(percent = 27)

/** The picture that stands for an activity. Decorative: the text next to it says the same. */
@Composable
fun HeroArt(activity: LiveActivity) {
    val environment = LocalIslandEnvironment.current
    val accent = environment.accentOf(activity)
    val art = environment.art[activity.artKey]
    Box(Modifier.size(HeroBaseSize)) {
        when (val content = activity.content) {
            is ActivityContent.Media -> Picture(art, R.drawable.ic_music_note, accent, TileShape)
            is ActivityContent.Progress -> Picture(art, R.drawable.ic_local_shipping, accent, TileShape)
            is ActivityContent.Message ->
                Picture(art.takeUnless { environment.hideMessages }, R.drawable.ic_chat_bubble, accent, CircleShape)
            is ActivityContent.Call ->
                Ringing(content.phase == ActivityContent.Call.Phase.RINGING) {
                    Picture(art, R.drawable.ic_call, accent, CircleShape)
                }
            is ActivityContent.Navigation -> Manoeuvre(art, accent)
            is ActivityContent.Timer ->
                Ringing(content.isFinished) { TimerRing(content.clock, content.isFinished, accent) }
            is ActivityContent.System -> Glyph(content.alert.icon, accent, CircleShape)
        }
    }
}

@Composable
private fun Picture(art: Art?, @DrawableRes fallback: Int, accent: Color, shape: Shape) {
    if (art == null) {
        Glyph(fallback, accent, shape)
    } else {
        Image(
            bitmap = art.image,
            contentDescription = null,
            modifier = Modifier.fillMaxSize().clip(if (art.style == Art.Style.ROUND) CircleShape else shape),
            contentScale = ContentScale.Crop,
        )
    }
}

@Composable
private fun Glyph(@DrawableRes icon: Int, accent: Color, shape: Shape) {
    Box(Modifier.fillMaxSize().clip(shape).background(accent), Alignment.Center) {
        Icon(
            painterResource(icon),
            contentDescription = null,
            modifier = Modifier.fillMaxWidth(0.62f).aspectRatio(1f),
            tint = Color.Black,
        )
    }
}

/** Navigation apps send the arrow as a white or tinted bitmap with transparent corners. */
@Composable
private fun Manoeuvre(art: Art?, accent: Color) {
    if (art == null) return Glyph(R.drawable.ic_navigation, accent, TileShape)
    Box(Modifier.fillMaxSize().clip(TileShape).background(Color(0xFF1C3A5E)), Alignment.Center) {
        Image(art.image, contentDescription = null, Modifier.fillMaxWidth(0.78f).aspectRatio(1f), contentScale = ContentScale.Fit)
    }
}

@Composable
private fun TimerRing(clock: LiveClock, finished: Boolean, accent: Color) {
    val total = clock.totalMs
    var remaining by remember(clock) { mutableFloatStateOf(ringFraction(clock)) }
    LaunchedEffect(clock) {
        while (clock.isRunning && total != null && remaining > 0f) {
            delay(clock.millisToNextTick(SystemClock.elapsedRealtime()))
            withFrameNanos { }
            remaining = ringFraction(clock)
        }
    }
    val sweep by animateFloatAsState(
        targetValue = if (finished || total == null) 1f else remaining,
        animationSpec = MaterialTheme.motionScheme.slowEffectsSpec(),
        label = "ring",
    )
    Box(Modifier.fillMaxSize(), Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = 6.dp.toPx()
            val inset = stroke / 2f
            val arc = Size(size.width - stroke, size.height - stroke)
            drawArc(accent.copy(alpha = 0.28f), 0f, 360f, false, Offset(inset, inset), arc, style = Stroke(stroke))
            drawArc(
                accent, -90f, 360f * sweep, false, Offset(inset, inset), arc,
                style = Stroke(stroke, cap = StrokeCap.Round),
            )
        }
        Icon(
            painterResource(if (clock.countsDown) R.drawable.ic_timer else R.drawable.ic_timelapse),
            contentDescription = null,
            modifier = Modifier.fillMaxWidth(0.52f).aspectRatio(1f),
            tint = accent,
        )
    }
}

private fun ringFraction(clock: LiveClock): Float {
    val total = clock.totalMs?.takeIf { it > 0 } ?: return 1f
    return (clock.valueAt(SystemClock.elapsedRealtime()).toFloat() / total).coerceIn(0f, 1f)
}

/** Shakes its content every now and then while something rings. Still otherwise. */
@Composable
private fun Ringing(active: Boolean, content: @Composable () -> Unit) {
    val reduced = LocalIslandEnvironment.current.reducedMotion
    val tilt = remember { Animatable(0f) }
    LaunchedEffect(active, reduced) {
        while (active && !reduced) {
            tilt.animateTo(0f, spring(dampingRatio = 0.16f, stiffness = 1_400f), initialVelocity = 520f)
            delay(700)
        }
    }
    Box(Modifier.fillMaxSize().graphicsLayer { rotationZ = tilt.value }) { content() }
}
