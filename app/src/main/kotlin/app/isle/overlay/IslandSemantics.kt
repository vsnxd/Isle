package app.isle.overlay

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import app.isle.R
import app.isle.core.ActivityContent
import app.isle.core.IslandState
import app.isle.core.LiveActivity
import app.isle.core.LiveClock
import app.isle.core.SystemAlert
import app.isle.core.mainActivity
import app.isle.gestures.Gesture
import app.isle.gestures.GestureMap
import app.isle.gestures.IslandAction
import app.isle.overlay.content.label
import app.isle.overlay.content.rememberSeconds
import app.isle.overlay.content.spokenClock
import app.isle.overlay.scene.Frame
import app.isle.overlay.scene.IslandSceneController
import kotlin.math.roundToInt

/**
 * What TalkBack finds on the resting island: one element that says what is going on, with every
 * gesture available as an action. An open card speaks for itself.
 *
 * Takes no touches, so it can sit on top of the island without getting in the way of a finger.
 *
 * @param fillsWindow true in a window that is exactly as large as the island, see [TouchPad]
 * @param canBringBack whether a dismissed activity is still going on
 * @param hideMessages keeps the sender of a message out of it, as on the lock screen
 */
@Composable
internal fun IslandSemantics(
    scene: IslandSceneController,
    fillsWindow: Boolean,
    hideMessages: Boolean,
    canBringBack: Boolean,
    gestures: GestureMap,
    onAction: (IslandAction, LiveActivity?) -> Unit,
) {
    val state = scene.state
    if (state is IslandState.Hidden || state is IslandState.Expanded) return
    val frame = scene.restingFrame ?: return
    val minTouch = scene.layout?.minTouch ?: return
    val main = state.mainActivity
    val others = listOfNotNull((state as? IslandState.Split)?.bubble) + scene.behind

    val spoken = when {
        main == null -> stringResource(R.string.island_idle)
        others.isEmpty() -> main.spoken(hideMessages)
        else -> stringResource(R.string.island_two, main.spoken(hideMessages), others.map { it.spoken(hideMessages) }.joinToString(". "))
    }
    val isMedia = main?.content is ActivityContent.Media
    val tapAction = when {
        main == null -> IslandAction.SCROLL_TO_TOP
        isMedia -> IslandAction.EXPAND
        else -> IslandAction.OPEN_APP
    }
    val holdAction = when {
        main == null -> IslandAction.QUICK_ACTIONS
        gestures.actionOn(Gesture.LONG_PRESS, main.content, isCard = false) == IslandAction.QUICK_ACTIONS -> IslandAction.QUICK_ACTIONS
        else -> IslandAction.EXPAND
    }
    val extra = buildList {
        if (main != null) {
            if (tapAction != IslandAction.EXPAND && holdAction != IslandAction.EXPAND) add(IslandAction.EXPAND)
            if (isMedia) {
                add(IslandAction.PLAY_PAUSE)
                add(IslandAction.OPEN_APP)
            }
            if (others.isNotEmpty()) add(IslandAction.SWITCH_ACTIVITY)
            add(IslandAction.COLLAPSE_OR_DISMISS)
            add(IslandAction.SCROLL_TO_TOP)
        } else {
            add(IslandAction.NOTIFICATION_SHADE)
        }
        if (canBringBack) add(IslandAction.BRING_BACK)
    }
    val tapLabel = stringResource(tapAction.label)
    val holdLabel = stringResource(holdAction.label)
    val actions = extra.map { action ->
        CustomAccessibilityAction(stringResource(action.label)) {
            onAction(action, main)
            true
        }
    }
    Box(
        (if (fillsWindow) Modifier.fillMaxSize() else Modifier.coverIsland(frame, minTouch))
            .semantics {
                contentDescription = spoken
                onClick(tapLabel) {
                    onAction(tapAction, main)
                    true
                }
                onLongClick(holdLabel) {
                    onAction(holdAction, main)
                    true
                }
                customActions = actions
            },
    )
}

/**
 * The pill above an open card, for screen readers. A click opens what it shows in place of the card, and
 * a second action brings out all cards. The cards themselves speak through their content.
 */
@Composable
internal fun PillSemantics(pill: IslandSceneController, hideMessages: Boolean, onExpand: (id: String?) -> Unit) {
    val state = pill.state
    val main = state.mainActivity ?: return
    val frame = pill.restingFrame ?: return
    val minTouch = pill.layout?.minTouch ?: return
    val others = listOfNotNull((state as? IslandState.Split)?.bubble) + pill.behind
    val spoken =
        if (others.isEmpty()) main.spoken(hideMessages)
        else stringResource(R.string.island_two, main.spoken(hideMessages), others.map { it.spoken(hideMessages) }.joinToString(". "))
    val openLabel = stringResource(IslandAction.EXPAND.label)
    val allLabel = stringResource(R.string.action_expand_all)
    Box(
        Modifier.coverIsland(frame, minTouch).semantics {
            contentDescription = spoken
            onClick(openLabel) {
                onExpand(main.id)
                true
            }
            customActions = listOf(
                CustomAccessibilityAction(allLabel) {
                    onExpand(null)
                    true
                },
            )
        },
    )
}

private fun Modifier.coverIsland(frame: Frame, minTouch: Float): Modifier = layout { measurable, parent ->
    val width = maxOf(frame.width, minTouch).roundToInt()
    val height = maxOf(frame.bottom, minTouch).roundToInt()
    val placeable = measurable.measure(Constraints.fixed(width, height))
    layout(parent.maxWidth, parent.maxHeight) {
        placeable.place(parent.maxWidth / 2 + (frame.centerX - width / 2f).roundToInt(), 0)
    }
}

/** One sentence per activity. Private message text is left to the card, which has to be opened. */
@Composable
private fun LiveActivity.spoken(hideMessages: Boolean): String = when (val content = content) {
    is ActivityContent.Media -> stringResource(
        if (content.isPlaying) R.string.spoken_playing else R.string.spoken_paused, content.title, content.artist,
    )
    is ActivityContent.Call ->
        if (content.phase == ActivityContent.Call.Phase.RINGING) stringResource(R.string.spoken_ringing, content.caller)
        else stringResource(R.string.spoken_call, content.caller).withTime(content.clock)
    is ActivityContent.Timer ->
        if (content.isFinished) stringResource(R.string.spoken_timer_done, content.label)
        else content.label.withTime(content.clock)
    is ActivityContent.Navigation -> stringResource(R.string.spoken_navigation, content.distance, content.instruction)
    is ActivityContent.Progress -> listOfNotNull(content.title, content.status, content.detail).joinToString(", ")
    is ActivityContent.Message -> {
        val who = if (hideMessages) appName else content.sender
        stringResource(if (content.isGeneral) R.string.spoken_notification else R.string.spoken_message, who)
    }
    is ActivityContent.System -> when (val alert = content.alert) {
        is SystemAlert.Charging -> stringResource(R.string.charging_level, alert.level)
        is SystemAlert.LowBattery -> stringResource(R.string.battery_left, alert.level)
        is SystemAlert.Bluetooth -> stringResource(
            if (alert.connected) R.string.spoken_bt_on else R.string.spoken_bt_off, alert.device,
        )
        is SystemAlert.Ringer -> stringResource(R.string.spoken_ringer, stringResource(alert.mode.label))
        SystemAlert.Flashlight -> stringResource(R.string.toggle_on, stringResource(R.string.action_flashlight))
    }
}

/** Follows the clock, because TalkBack may get here long after the island last changed. */
@Composable
private fun String.withTime(clock: LiveClock?): String =
    if (clock == null) this
    else stringResource(R.string.spoken_clock, this, spokenClock(clock, rememberSeconds(clock)))
