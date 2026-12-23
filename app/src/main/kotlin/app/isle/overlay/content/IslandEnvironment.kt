package app.isle.overlay.content

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.Dp
import app.isle.core.ActivityCommand
import app.isle.core.ActivityContent
import app.isle.core.LiveActivity
import app.isle.core.SystemAlert
import app.isle.gestures.IslandAction
import app.isle.overlay.scene.IslandDimens
import app.isle.settings.Outline
import app.isle.settings.OutlineStyle

/** A picture shown in the island, with the colour that goes with it. */
@Stable
class Art(
    val image: ImageBitmap,
    /** ARGB, already bright enough to read on black. */
    val accent: Int? = null,
    val style: Style = Style.TILE,
) {
    enum class Style { TILE, ROUND }
}

fun interface ArtSource {
    /** Reads snapshot state, so a composable updates when the picture arrives. */
    operator fun get(key: String?): Art?
}

enum class AccentMode { FROM_CONTENT, DYNAMIC, WHITE }

/** Switches shown in the quick actions card. */
@Stable
interface QuickToggles {
    val flashlightOn: Boolean
    val ringer: SystemAlert.Ringer.Mode

    object None : QuickToggles {
        override val flashlightOn = false
        override val ringer = SystemAlert.Ringer.Mode.SOUND
    }
}

/** Everything the island's content needs from the outside, for the overlay and the preview alike. */
@Stable
class IslandEnvironment(
    val art: ArtSource,
    val toggles: QuickToggles = QuickToggles.None,
    val accentMode: AccentMode = AccentMode.FROM_CONTENT,
    val dynamicAccent: Color = Color.White,
    val keyline: Boolean = true,
    /** Around the camera while the island is empty. Null without one. */
    val outline: OutlineLook? = null,
    val reducedMotion: Boolean = false,
    /** For controls. A small island counts in smaller dp, but fingers do not shrink with it. */
    val minTouch: Dp = IslandDimens.MinTouch,
    /** Neither text nor sender of a message may show, for example on the lock screen. */
    val hideMessages: Boolean = false,
    val perform: (activityId: String, command: ActivityCommand) -> Unit = { _, _ -> },
    val run: (IslandAction) -> Unit = {},
    val collapse: () -> Unit = {},
    /** The reply field needs the keyboard, which only a focusable window can have. */
    val onTyping: (Boolean) -> Unit = {},
    val tick: () -> Unit = {},
    /** Called by a control under the finger that wants sideways drags for itself. */
    val claimSideways: () -> Unit = {},
)

val LocalIslandEnvironment = staticCompositionLocalOf {
    IslandEnvironment(art = { null })
}

/**
 * The rim of an activity further down in a stack. Opaque, so that it reads the same on every background,
 * and darker than the accent, so that it stays behind the content.
 */
fun IslandEnvironment.edgeOf(activity: LiveActivity): Color = lerp(IslandColors.Rim, accentOf(activity), 0.78f)

/** The outline around the camera, ready to be drawn. */
@Immutable
data class OutlineLook(val style: OutlineStyle, val color: Color, val speed: Float)

/** Null when there is no outline. */
fun Outline.shown(wallpaper: Color): OutlineLook? =
    if (enabled) OutlineLook(style, color?.let { Color(it) } ?: wallpaper, speed) else null

object IslandColors {
    val Text = Color.White
    val Muted = Color(0xFFB4B4BB)
    val Faint = Color(0x29FFFFFF)
    val Tile = Color(0x24FFFFFF)
    val Green = Color(0xFF4ADE80)
    val AnswerGreen = Color(0xFF22B455)
    val Red = Color(0xFFFF6B61)
    val DeclineRed = Color(0xFFE5392F)
    val Orange = Color(0xFFFFB13B)
    val Blue = Color(0xFF6CB4FF)
    val Yellow = Color(0xFFFFE066)
    val Rim = Color(0xFF2C2C31)
}

/** The colour of an activity. Calls stay green and warnings red, whatever the setting. */
fun IslandEnvironment.accentOf(activity: LiveActivity): Color {
    val content = activity.content
    if (content is ActivityContent.Call) return IslandColors.Green
    if (content is ActivityContent.System && content.alert is SystemAlert.LowBattery) return IslandColors.Red
    return when (accentMode) {
        AccentMode.WHITE -> IslandColors.Text
        AccentMode.DYNAMIC -> dynamicAccent
        AccentMode.FROM_CONTENT ->
            (activity.accent ?: art[activity.artKey]?.accent)?.let { Color(it) } ?: content.defaultAccent()
    }
}

private fun ActivityContent.defaultAccent(): Color = when (this) {
    is ActivityContent.Call -> IslandColors.Green
    is ActivityContent.Timer -> IslandColors.Orange
    is ActivityContent.Navigation -> IslandColors.Blue
    is ActivityContent.Media, is ActivityContent.Progress, is ActivityContent.Message -> IslandColors.Text
    is ActivityContent.System -> when (val alert = alert) {
        is SystemAlert.Charging -> IslandColors.Green
        is SystemAlert.LowBattery -> IslandColors.Red
        is SystemAlert.Bluetooth -> IslandColors.Blue
        is SystemAlert.Ringer ->
            if (alert.mode == SystemAlert.Ringer.Mode.SILENT) IslandColors.Red else IslandColors.Text
        SystemAlert.Flashlight -> IslandColors.Yellow
    }
}
