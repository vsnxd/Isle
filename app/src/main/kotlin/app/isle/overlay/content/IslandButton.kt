package app.isle.overlay.content

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.isle.design.IslandType
import app.isle.overlay.scene.lerp

/** Round button that squashes into a rounded square under the finger. */
@Composable
fun IslandIconButton(
    @DrawableRes icon: Int,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 48.dp,
    iconSize: Dp = size * 0.5f,
    container: Color = IslandColors.Tile,
    tint: Color = IslandColors.Text,
    enabled: Boolean = true,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by pressAmount(interaction)
    Box(
        modifier
            // The visual may be smaller, the target never is.
            .size(maxOf(size, LocalIslandEnvironment.current.minTouch))
            .clickable(interaction, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(size)
                .graphicsLayer {
                    scaleX = lerp(1f, 0.9f, pressed)
                    scaleY = lerp(1f, 0.9f, pressed)
                    alpha = if (enabled) 1f else 0.38f
                    shape = RoundedCornerShape(percent = lerp(50f, 30f, pressed.coerceIn(0f, 1f)).toInt())
                    clip = true
                }
                .background(container),
            contentAlignment = Alignment.Center,
        ) {
            Icon(painterResource(icon), contentDescription = null, Modifier.size(iconSize), tint)
        }
    }
}

/** Text button for actions copied from a notification. */
@Composable
fun IslandTextButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    container: Color = IslandColors.Tile,
    color: Color = IslandColors.Text,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by pressAmount(interaction)
    val minTouch = LocalIslandEnvironment.current.minTouch
    Box(
        modifier
            .defaultMinSize(minHeight = minTouch, minWidth = minTouch)
            .clickable(interaction, indication = null, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .graphicsLayer {
                    scaleX = lerp(1f, 0.95f, pressed)
                    scaleY = lerp(1f, 0.92f, pressed)
                    shape = RoundedCornerShape(percent = lerp(50f, 32f, pressed.coerceIn(0f, 1f)).toInt())
                    clip = true
                }
                .background(container)
                .defaultMinSize(minHeight = 40.dp)
                .padding(horizontal = 16.dp, vertical = 9.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(text, style = IslandType.Body, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** 0 at rest, 1 fully pressed, with the overshoot of the current motion scheme. */
@Composable
internal fun pressAmount(interaction: MutableInteractionSource) = animateFloatAsState(
    targetValue = if (interaction.collectIsPressedAsState().value) 1f else 0f,
    animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
    label = "press",
)
