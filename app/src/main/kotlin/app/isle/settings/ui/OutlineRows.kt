package app.isle.settings.ui

import android.graphics.Color.HSVToColor
import android.graphics.Color.colorToHSV
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.isle.R
import app.isle.settings.Outline
import app.isle.settings.OutlineStyle
import kotlin.math.roundToInt

private class Swatch(@StringRes val name: Int, val color: Color?)

/** Null is the colour of the wallpaper. */
private val Swatches = listOf(
    Swatch(R.string.colour_wallpaper, null),
    Swatch(R.string.colour_white, Color.White),
    Swatch(R.string.colour_red, Color(0xFFFF5A52)),
    Swatch(R.string.colour_orange, Color(0xFFFF9F2E)),
    Swatch(R.string.colour_yellow, Color(0xFFFFE066)),
    Swatch(R.string.colour_green, Color(0xFF4ADE80)),
    Swatch(R.string.colour_blue, Color(0xFF4DA3FF)),
    Swatch(R.string.colour_purple, Color(0xFFA78BFA)),
    Swatch(R.string.colour_pink, Color(0xFFFF7AB8)),
)

/** Everything about the outline around the camera, as rows of one group. */
@Composable
internal fun GroupScope.OutlineRows(outline: Outline, onChange: (Outline) -> Unit) {
    toggle(
        title = stringResource(R.string.outline_switch),
        checked = outline.enabled,
        onChange = { onChange(outline.copy(enabled = it)) },
        detail = stringResource(R.string.outline_switch_detail),
    )
    if (!outline.enabled) return
    for (style in OutlineStyle.entries) {
        choice(
            title = stringResource(style.title),
            selected = outline.style == style,
            onSelect = { onChange(outline.copy(style = style)) },
        )
    }
    val pick = stringResource(R.string.outline_colour)
    val own = stringResource(R.string.outline_own_colour)
    val thickness = stringResource(R.string.outline_thickness)
    val speed = stringResource(R.string.outline_speed)
    if (outline.style != OutlineStyle.RAINBOW) panel {
        Text(pick, style = MaterialTheme.typography.bodyLarge)
        Swatches(outline.color) { onChange(outline.copy(color = it)) }
    }
    if (outline.style != OutlineStyle.RAINBOW) slider(
        own, hueOf(outline.color), 0f..360f, 5f, { "${it.roundToInt()}°" },
        { onChange(outline.copy(color = HSVToColor(floatArrayOf(it, 0.7f, 1f)))) },
    )
    slider(
        thickness, outline.thickness, Outline.MIN..Outline.MAX, 0.5f, { "$it dp" },
        { onChange(outline.copy(thickness = it)) },
    )
    if (outline.style.moves) slider(
        speed, outline.speed, 0.25f..3f, 0.25f, { "$it×" },
        { onChange(outline.copy(speed = it)) },
    )
}

private val OutlineStyle.title: Int
    get() = when (this) {
        OutlineStyle.SOLID -> R.string.outline_solid
        OutlineStyle.RAINBOW -> R.string.outline_rainbow
        OutlineStyle.PULSE -> R.string.outline_pulse
        OutlineStyle.COMET -> R.string.outline_comet
    }

private fun hueOf(color: Int?): Float = FloatArray(3).also { colorToHSV(color ?: 0, it) }[0]

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Swatches(selected: Int?, onPick: (Int?) -> Unit) {
    FlowRow(Modifier.padding(top = 6.dp)) {
        for (swatch in Swatches) {
            val name = stringResource(swatch.name)
            val argb = swatch.color?.toArgb()
            val isSelected = argb == selected
            val fill = swatch.color ?: MaterialTheme.colorScheme.primary
            Box(
                Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .selectable(isSelected, role = Role.RadioButton) { onPick(argb) }
                    .semantics { contentDescription = name },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier.size(34.dp).background(fill, CircleShape).border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    if (isSelected) {
                        Icon(
                            painterResource(R.drawable.ic_check), contentDescription = null, Modifier.size(20.dp),
                            tint = if (fill.luminance() > 0.4f) Color.Black else Color.White,
                        )
                    }
                }
            }
        }
    }
}
