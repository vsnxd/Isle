package app.isle.overlay.content

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import app.isle.R
import app.isle.core.SystemAlert
import app.isle.gestures.IslandAction

@get:DrawableRes
val IslandAction.icon: Int
    get() = when (this) {
        IslandAction.NONE -> R.drawable.ic_do_not_disturb_on
        IslandAction.SCROLL_TO_TOP -> R.drawable.ic_vertical_align_top
        IslandAction.OPEN_APP -> R.drawable.ic_open_in_new
        IslandAction.EXPAND -> R.drawable.ic_keyboard_arrow_down
        IslandAction.COLLAPSE_OR_DISMISS -> R.drawable.ic_keyboard_arrow_up
        IslandAction.SWITCH_ACTIVITY -> R.drawable.ic_swap_horiz
        IslandAction.BRING_BACK -> R.drawable.ic_undo
        IslandAction.QUICK_ACTIONS -> R.drawable.ic_apps
        IslandAction.NOTIFICATION_SHADE -> R.drawable.ic_notifications
        IslandAction.QUICK_SETTINGS -> R.drawable.ic_tune
        IslandAction.PLAY_PAUSE -> R.drawable.ic_play_arrow
        IslandAction.NEXT_TRACK -> R.drawable.ic_skip_next
        IslandAction.PREVIOUS_TRACK -> R.drawable.ic_skip_previous
        IslandAction.FLASHLIGHT -> R.drawable.ic_flashlight_on
        IslandAction.RINGER -> R.drawable.ic_volume_up
        IslandAction.SCREENSHOT -> R.drawable.ic_screenshot_region
        IslandAction.LOCK_SCREEN -> R.drawable.ic_lock
        IslandAction.POWER_MENU -> R.drawable.ic_power_settings_new
        IslandAction.RECENTS -> R.drawable.ic_layers
        IslandAction.ISLE_SETTINGS -> R.drawable.ic_settings
    }

@get:StringRes
val IslandAction.label: Int
    get() = when (this) {
        IslandAction.NONE -> R.string.action_none
        IslandAction.SCROLL_TO_TOP -> R.string.action_scroll_to_top
        IslandAction.OPEN_APP -> R.string.action_open_app
        IslandAction.EXPAND -> R.string.action_expand
        IslandAction.COLLAPSE_OR_DISMISS -> R.string.action_collapse
        IslandAction.SWITCH_ACTIVITY -> R.string.action_switch
        IslandAction.BRING_BACK -> R.string.action_bring_back
        IslandAction.QUICK_ACTIONS -> R.string.action_quick_actions
        IslandAction.NOTIFICATION_SHADE -> R.string.action_shade
        IslandAction.QUICK_SETTINGS -> R.string.action_quick_settings
        IslandAction.PLAY_PAUSE -> R.string.action_play_pause
        IslandAction.NEXT_TRACK -> R.string.action_next
        IslandAction.PREVIOUS_TRACK -> R.string.action_previous
        IslandAction.FLASHLIGHT -> R.string.action_flashlight
        IslandAction.RINGER -> R.string.action_ringer
        IslandAction.SCREENSHOT -> R.string.action_screenshot
        IslandAction.LOCK_SCREEN -> R.string.action_lock
        IslandAction.POWER_MENU -> R.string.action_power
        IslandAction.RECENTS -> R.string.action_recents
        IslandAction.ISLE_SETTINGS -> R.string.action_isle_settings
    }

@get:DrawableRes
val SystemAlert.icon: Int
    get() = when (this) {
        is SystemAlert.Charging -> R.drawable.ic_bolt
        is SystemAlert.LowBattery -> R.drawable.ic_battery_alert
        is SystemAlert.Bluetooth -> if (connected) R.drawable.ic_headphones else R.drawable.ic_bluetooth
        is SystemAlert.Ringer -> mode.icon
        SystemAlert.Flashlight -> R.drawable.ic_flashlight_on
    }

@get:DrawableRes
val SystemAlert.Ringer.Mode.icon: Int
    get() = when (this) {
        SystemAlert.Ringer.Mode.SOUND -> R.drawable.ic_volume_up
        SystemAlert.Ringer.Mode.VIBRATE -> R.drawable.ic_vibration
        SystemAlert.Ringer.Mode.SILENT -> R.drawable.ic_volume_off
    }

@get:StringRes
val SystemAlert.Ringer.Mode.label: Int
    get() = when (this) {
        SystemAlert.Ringer.Mode.SOUND -> R.string.ringer_sound
        SystemAlert.Ringer.Mode.VIBRATE -> R.string.ringer_vibrate
        SystemAlert.Ringer.Mode.SILENT -> R.string.ringer_silent
    }
