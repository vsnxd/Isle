package app.isle.settings.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.isle.R
import app.isle.gestures.Gesture
import app.isle.gestures.GestureMap
import app.isle.gestures.IslandAction
import app.isle.overlay.content.icon
import app.isle.overlay.content.label
import app.isle.settings.IsleSettings

private data class Editing(val gesture: Gesture, val isActive: Boolean)

/** Every gesture, for the empty and for the busy island, with what it does. */
@Composable
internal fun GesturesScreen(settings: IsleSettings, update: Update, onBack: () -> Unit) {
    var editing by remember { mutableStateOf<Editing?>(null) }
    val map = settings.gestures

    SettingsPage(title = stringResource(R.string.gestures_title), onBack = onBack) {
        item {
            Group {
                toggle(
                    title = stringResource(R.string.gestures_hold),
                    checked = map.holdsForQuickActions,
                    onChange = { on ->
                        val action = if (on) IslandAction.QUICK_ACTIONS else GestureMap.DefaultActive.getValue(Gesture.LONG_PRESS)
                        update { it.copy(gestures = it.gestures.with(Gesture.LONG_PRESS, isActive = true, action)) }
                    },
                    detail = stringResource(R.string.gestures_hold_detail),
                    icon = IslandAction.QUICK_ACTIONS.icon,
                )
            }
        }
        for (isActive in listOf(false, true)) {
            item {
                Group(stringResource(if (isActive) R.string.gestures_active else R.string.gestures_idle)) {
                    for (gesture in Gesture.entries) {
                        val action = map.actionFor(gesture, isActive)
                        link(
                            title = stringResource(gesture.title),
                            onClick = { editing = Editing(gesture, isActive) },
                            value = stringResource(action.label),
                            leading = { RowIcon(action.icon) },
                        )
                    }
                }
            }
        }
        item { Note(stringResource(R.string.gestures_note)) }
        if (map != GestureMap()) {
            item {
                OutlinedButton(onClick = { update { it.copy(gestures = GestureMap()) } }) {
                    Text(stringResource(R.string.gestures_reset))
                }
            }
        }
    }

    editing?.let { edit ->
        ActionSheet(
            edit = edit,
            current = map.actionFor(edit.gesture, edit.isActive),
            onPick = { action -> update { it.copy(gestures = it.gestures.with(edit.gesture, edit.isActive, action)) } },
            onClose = { editing = null },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ActionSheet(edit: Editing, current: IslandAction, onPick: (IslandAction) -> Unit, onClose: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onClose) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).navigationBarsPadding()) {
            Text(
                stringResource(edit.gesture.title),
                Modifier.padding(start = 16.dp, bottom = 12.dp).semantics { heading() },
                style = MaterialTheme.typography.headlineSmall,
            )
            Group {
                for (action in GestureMap.choices(edit.isActive)) {
                    choice(
                        title = stringResource(action.label),
                        selected = action == current,
                        onSelect = {
                            onPick(action)
                            onClose()
                        },
                        leading = { RowIcon(action.icon) },
                    )
                }
            }
        }
    }
}

private val Gesture.title: Int
    get() = when (this) {
        Gesture.TAP -> R.string.gesture_tap
        Gesture.DOUBLE_TAP -> R.string.gesture_double_tap
        Gesture.LONG_PRESS -> R.string.gesture_long_press
        Gesture.SWIPE_LEFT -> R.string.gesture_left
        Gesture.SWIPE_RIGHT -> R.string.gesture_right
        Gesture.SWIPE_UP -> R.string.gesture_up
        Gesture.SWIPE_DOWN -> R.string.gesture_down
    }
