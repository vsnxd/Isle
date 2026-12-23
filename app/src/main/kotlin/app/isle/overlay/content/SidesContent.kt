package app.isle.overlay.content

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.isle.R
import app.isle.core.ActivityContent
import app.isle.core.LiveActivity
import app.isle.core.SystemAlert
import app.isle.design.IslandType
import app.isle.overlay.scene.IslandDimens

/** Left of the camera: room for the hero, plus a label in wide alerts. */
@Composable
fun SidesLead(activity: LiveActivity, wide: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Spacer(Modifier.size(IslandDimens.SidesHero))
        val label = if (wide) activity.alertLabel() else null
        if (label != null) CompactText(label, IslandColors.Text, Modifier.padding(start = 7.dp, end = 2.dp))
    }
}

/** Right of the camera: the one thing worth knowing at a glance. */
@Composable
fun SidesTrail(activity: LiveActivity, wide: Boolean) {
    val accent = LocalIslandEnvironment.current.accentOf(activity)
    when (val content = activity.content) {
        is ActivityContent.Media -> Waveform(content.isPlaying, accent, Modifier.padding(end = 2.dp))
        is ActivityContent.Call -> {
            val clock = content.clock
            if (clock != null) RollingClock(clock, IslandType.Compact, accent, Modifier.padding(horizontal = 4.dp))
            else CompactText(stringResource(R.string.call_incoming_short), accent, Modifier.padding(horizontal = 4.dp))
        }
        is ActivityContent.Timer ->
            if (content.isFinished) {
                CompactText(stringResource(R.string.timer_done), accent, Modifier.padding(horizontal = 4.dp))
            } else {
                RollingClock(content.clock, IslandType.Compact, accent, Modifier.padding(horizontal = 4.dp))
            }
        is ActivityContent.Navigation -> RollingCompact(content.distance.ifBlank { content.instruction }, accent)
        is ActivityContent.Progress -> {
            val status = content.status
            val fraction = content.fraction
            when {
                status != null -> RollingCompact(status, accent)
                fraction != null -> MiniRing(fraction, accent)
                else -> BusyDots(accent)
            }
        }
        is ActivityContent.Message -> CompactText(content.sender, IslandColors.Text)
        is ActivityContent.System -> AlertValue(content.alert, accent, wide)
    }
}

@Composable
private fun LiveActivity.alertLabel(): String? {
    val alert = (content as? ActivityContent.System)?.alert ?: return null
    return when (alert) {
        is SystemAlert.Charging -> stringResource(R.string.alert_charging)
        is SystemAlert.LowBattery -> stringResource(R.string.alert_low_battery)
        is SystemAlert.Bluetooth -> alert.device
        is SystemAlert.Ringer -> stringResource(R.string.alert_ringer)
        SystemAlert.Flashlight -> stringResource(R.string.action_flashlight)
    }
}

@Composable
private fun AlertValue(alert: SystemAlert, accent: Color, wide: Boolean) {
    when (alert) {
        is SystemAlert.Charging -> BatteryValue(alert.level, accent)
        is SystemAlert.LowBattery -> BatteryValue(alert.level, accent)
        is SystemAlert.Bluetooth ->
            CompactText(stringResource(if (alert.connected) R.string.bt_connected else R.string.bt_disconnected), accent)
        is SystemAlert.Ringer -> CompactText(stringResource(alert.mode.label), accent)
        SystemAlert.Flashlight ->
            CompactText(stringResource(R.string.flashlight_state), accent, Modifier.padding(horizontal = if (wide) 0.dp else 4.dp))
    }
}

@Composable
private fun BatteryValue(level: Int, accent: Color) {
    Row(Modifier.padding(end = 4.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
        RollingText("$level%", IslandType.Compact, accent)
        var shown by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) { shown = true }
        val fill by animateFloatAsState(
            targetValue = if (shown) level / 100f else 0f,
            animationSpec = MaterialTheme.motionScheme.slowSpatialSpec(),
            label = "battery",
        )
        Canvas(Modifier.size(27.dp, 13.dp)) {
            val tip = 2.5.dp.toPx()
            val body = Size(size.width - tip - 1.dp.toPx(), size.height)
            drawRoundRect(accent.copy(alpha = 0.32f), size = body, cornerRadius = CornerRadius(4.5.dp.toPx()))
            drawRoundRect(
                accent,
                size = Size(body.width * fill.coerceIn(0.08f, 1f), body.height),
                cornerRadius = CornerRadius(4.5.dp.toPx()),
            )
            drawRoundRect(
                accent.copy(alpha = 0.32f),
                topLeft = Offset(size.width - tip, size.height * 0.3f),
                size = Size(tip, size.height * 0.4f),
                cornerRadius = CornerRadius(tip / 2f),
            )
        }
    }
}

@Composable
private fun MiniRing(fraction: Float, accent: Color) {
    val sweep by animateFloatAsState(
        targetValue = fraction.coerceIn(0f, 1f),
        animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
        label = "progress",
    )
    Canvas(Modifier.padding(end = 2.dp).size(20.dp)) {
        val stroke = 3.6.dp.toPx()
        val inset = stroke / 2f
        val arc = Size(size.width - stroke, size.height - stroke)
        drawArc(accent.copy(alpha = 0.3f), 0f, 360f, false, Offset(inset, inset), arc, style = Stroke(stroke))
        drawArc(accent, -90f, 360f * sweep, false, Offset(inset, inset), arc, style = Stroke(stroke, cap = StrokeCap.Round))
    }
}

/** Progress of unknown length. Three still dots, because a spinner would never let the display rest. */
@Composable
private fun BusyDots(accent: Color) {
    Canvas(Modifier.padding(horizontal = 4.dp).size(20.dp, 6.dp)) {
        repeat(3) { index ->
            drawCircle(
                accent.copy(alpha = 0.45f + 0.25f * index),
                radius = size.height / 2f,
                center = Offset(size.height / 2f + index * (size.width - size.height) / 2f, size.height / 2f),
            )
        }
    }
}

@Composable
private fun RollingCompact(text: String, color: Color) {
    // Long texts need an ellipsis, which separate wheels cannot provide.
    if (text.length > 9) CompactText(text, color, Modifier.padding(horizontal = 4.dp))
    else RollingText(text, IslandType.Compact, color, Modifier.padding(horizontal = 4.dp))
}

@Composable
private fun CompactText(text: String, color: Color, modifier: Modifier = Modifier) {
    Text(text, modifier, color, style = IslandType.Compact, maxLines = 1, overflow = TextOverflow.Ellipsis)
}
