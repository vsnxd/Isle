package app.isle.settings

import app.isle.core.ActivityTier
import app.isle.design.MotionPreset
import app.isle.gestures.GestureMap
import app.isle.overlay.content.AccentMode
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Everything the person can change. Stored as one JSON file on the device. */
@Serializable
data class IsleSettings(
    val enabled: Boolean = true,
    val onboarded: Boolean = false,
    /** Only ever set by the agree button on the accessibility disclosure. */
    val accessibilityConsent: Boolean = false,
    /** Manual corrections, one per physical display, so both screens of a foldable can differ. */
    val placements: Map<String, Placement> = emptyMap(),
    val look: Look = Look(),
    val motion: Motion = Motion(),
    val gestures: GestureMap = GestureMap(),
    val scroll: Scroll = Scroll(),
    val activities: Activities = Activities(),
    val visibility: Visibility = Visibility(),
    val appRules: Map<String, AppRule> = emptyMap(),
) {
    fun ruleFor(packageName: String?): AppRule = packageName?.let { appRules[it] } ?: AppRule.None

    /** Stores a rule, or forgets the app when the rule no longer changes anything. */
    fun withRule(packageName: String, rule: AppRule): IsleSettings =
        copy(appRules = if (rule == AppRule.None) appRules - packageName else appRules + (packageName to rule))
}

/** Offsets in dp on top of what was detected. */
@Serializable
data class Placement(
    val x: Float = 0f,
    val y: Float = 0f,
    /** On top of the diameter of the empty island. Kept under the name it had when it was only the height. */
    @SerialName("height") val size: Float = 0f,
)

@Serializable
data class Look(
    val accent: AccentMode = AccentMode.FROM_CONTENT,
    /** Hairline around an active island, so its edge shows on dark wallpapers. */
    val keyline: Boolean = true,
    val outline: Outline = Outline(),
)

/** A ring around the camera while the island is empty. */
@Serializable
data class Outline(
    val enabled: Boolean = false,
    val style: OutlineStyle = OutlineStyle.SOLID,
    /** ARGB. Null follows the wallpaper. Without meaning for the rainbow. */
    val color: Int? = null,
    /** In dp. */
    val thickness: Float = 2f,
    /** Of a style that moves. 1 is normal. */
    val speed: Float = 1f,
) {
    companion object {
        const val MIN = 1f
        const val MAX = 6f
    }
}

@Serializable
enum class OutlineStyle {
    SOLID,
    RAINBOW,
    PULSE,

    /** A light that runs around the camera. */
    COMET,
    ;

    val moves: Boolean get() = this != SOLID
}

@Serializable
data class Motion(
    val preset: MotionPreset = MotionPreset.EXPRESSIVE,
    /** On top of the system's "Remove animations", which always wins. */
    val reduce: Boolean = false,
    val haptics: Boolean = true,
)

@Serializable
data class Scroll(
    val enabled: Boolean = true,
    /** Null follows the height of the status bar. */
    val stripHeight: Int? = null,
) {
    companion object {
        val StripHeights = 16..64
    }
}

@Serializable
data class Activities(
    val order: List<ActivityTier> = ActivityTier.DefaultOrder,
    /** Shows that there is more than one activity, in the way [stacked] says. */
    val split: Boolean = true,
    /** One on top of the other instead of side by side. */
    val stacked: Boolean = false,
    val sources: Set<Source> = Source.entries.toSet(),
    val alerts: Set<Alert> = Alert.entries.toSet(),
    /** The island shows every pop-up, and Android none. Needs a permission from ADB. */
    val replacePopups: Boolean = false,
)

@Serializable
enum class Source { CALLS, TIMERS, NAVIGATION, MEDIA, PROGRESS, MESSAGES, SYSTEM }

@Serializable
enum class Alert { CHARGING, LOW_BATTERY, BLUETOOTH, RINGER, FLASHLIGHT }

@Serializable
data class Visibility(
    val hideInFullscreen: Boolean = true,
    val hideInGames: Boolean = true,
    val hideOnLockScreen: Boolean = true,
    val hideInLandscape: Boolean = false,
)

@Serializable
data class AppRule(
    /** No island while this app is in front. */
    val hideIsland: Boolean = false,
    /** Nothing from this app appears in the island. */
    val muted: Boolean = false,
    /** The tap strip stays off in this app. */
    val noScroll: Boolean = false,
) {
    companion object {
        val None = AppRule()
    }
}
