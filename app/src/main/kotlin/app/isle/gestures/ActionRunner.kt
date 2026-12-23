package app.isle.gestures

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import app.isle.MainActivity
import app.isle.core.ActivityCommand
import app.isle.core.Cue
import app.isle.core.IslandEvent
import app.isle.core.IslandState
import app.isle.core.IslandStore
import app.isle.core.LiveActivity
import app.isle.events.ActivityHub
import app.isle.events.DeviceToggles
import app.isle.overlay.Haptics
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Carries out whatever a gesture or a quick action stands for. */
internal class ActionRunner(
    private val service: AccessibilityService,
    private val scope: CoroutineScope,
    private val store: IslandStore,
    private val hub: ActivityHub,
    private val toggles: DeviceToggles,
    private val haptics: Haptics,
    private val scrollToTop: () -> Unit,
) {
    fun run(action: IslandAction, target: LiveActivity? = null) {
        when (action) {
            IslandAction.NONE -> Unit
            IslandAction.SCROLL_TO_TOP -> scrollToTop()
            IslandAction.OPEN_APP -> if (target == null) haptics.play(Cue.LIMIT) else open(target)
            IslandAction.EXPAND -> store.dispatch(IslandEvent.Expand(target?.id))
            IslandAction.COLLAPSE_OR_DISMISS -> store.dispatch(IslandEvent.Dismiss(target?.id))
            IslandAction.SWITCH_ACTIVITY -> store.dispatch(IslandEvent.Switch(1))
            IslandAction.BRING_BACK -> store.dispatch(IslandEvent.BringBack)
            IslandAction.QUICK_ACTIONS -> store.dispatch(IslandEvent.OpenQuickActions)
            IslandAction.NOTIFICATION_SHADE -> global(AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS)
            IslandAction.QUICK_SETTINGS -> global(AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS)
            IslandAction.PLAY_PAUSE -> media(target, ActivityCommand.PlayPause)
            IslandAction.NEXT_TRACK -> media(target, ActivityCommand.SkipNext)
            IslandAction.PREVIOUS_TRACK -> media(target, ActivityCommand.SkipPrevious)
            IslandAction.FLASHLIGHT -> confirm(toggles.toggleFlashlight())
            IslandAction.RINGER -> confirm(toggles.cycleRinger())
            IslandAction.SCREENSHOT -> scope.launch {
                collapse()
                // Let the card disappear first, otherwise it is the first thing in the picture.
                delay(SCREENSHOT_DELAY_MS)
                service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_TAKE_SCREENSHOT)
            }
            IslandAction.LOCK_SCREEN -> global(AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN)
            IslandAction.POWER_MENU -> global(AccessibilityService.GLOBAL_ACTION_POWER_DIALOG)
            IslandAction.RECENTS -> global(AccessibilityService.GLOBAL_ACTION_RECENTS)
            IslandAction.ISLE_SETTINGS -> {
                collapse()
                service.startActivity(
                    Intent(service, MainActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                )
            }
        }
    }

    private fun open(target: LiveActivity) {
        haptics.confirm()
        collapse()
        hub.perform(target.id, ActivityCommand.Open)
    }

    private fun media(target: LiveActivity?, command: ActivityCommand) {
        if (target == null) return haptics.play(Cue.LIMIT)
        haptics.confirm()
        hub.perform(target.id, command)
    }

    private fun global(action: Int) {
        collapse()
        confirm(service.performGlobalAction(action))
    }

    private fun confirm(worked: Boolean) = if (worked) haptics.confirm() else haptics.play(Cue.LIMIT)

    private fun collapse() {
        val state = store.model.value.state
        if (state is IslandState.Expanded || state is IslandState.Peek) store.dispatch(IslandEvent.Collapse)
    }

    private companion object {
        const val SCREENSHOT_DELAY_MS = 420L
    }
}
