package app.isle.settings.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import app.isle.R
import app.isle.core.IslandEvent
import app.isle.design.MotionPreset
import app.isle.settings.IsleSettings
import kotlinx.coroutines.delay

/** How the island moves. Every choice is shown right away. */
@Composable
internal fun MotionScreen(settings: IsleSettings, update: Update, onBack: () -> Unit) {
    val stage = rememberPreviewStage(settings)
    var rehearsals by remember { mutableIntStateOf(0) }

    LaunchedEffect(rehearsals) {
        if (rehearsals == 0) return@LaunchedEffect
        stage.store.dispatch(IslandEvent.Collapse)
        delay(150)
        stage.store.dispatch(IslandEvent.Expand())
        delay(1_300)
        stage.store.dispatch(IslandEvent.Collapse)
    }

    SettingsPage(
        title = stringResource(R.string.motion_title),
        onBack = onBack,
        pinned = { IslandPreview(stage, settings, stringResource(R.string.preview_description)) },
    ) {
        item {
            Group(stringResource(R.string.motion_character)) {
                for (preset in MotionPreset.entries) {
                    choice(
                        title = stringResource(preset.title),
                        selected = settings.motion.preset == preset,
                        onSelect = {
                            update { it.copy(motion = it.motion.copy(preset = preset)) }
                            rehearsals++
                        },
                        detail = stringResource(preset.detail),
                    )
                }
            }
        }
        item {
            Group {
                toggle(
                    title = stringResource(R.string.motion_reduce),
                    checked = settings.motion.reduce,
                    onChange = { on ->
                        update { it.copy(motion = it.motion.copy(reduce = on)) }
                        rehearsals++
                    },
                    detail = stringResource(R.string.motion_reduce_detail),
                )
                toggle(
                    title = stringResource(R.string.motion_haptics),
                    checked = settings.motion.haptics,
                    onChange = { on -> update { it.copy(motion = it.motion.copy(haptics = on)) } },
                    detail = stringResource(R.string.motion_haptics_detail),
                )
            }
        }
    }
}

private val MotionPreset.title: Int
    get() = when (this) {
        MotionPreset.CALM -> R.string.preset_calm
        MotionPreset.EXPRESSIVE -> R.string.preset_expressive
        MotionPreset.EXTRA_BOUNCY -> R.string.preset_bouncy
    }

private val MotionPreset.detail: Int
    get() = when (this) {
        MotionPreset.CALM -> R.string.preset_calm_detail
        MotionPreset.EXPRESSIVE -> R.string.preset_expressive_detail
        MotionPreset.EXTRA_BOUNCY -> R.string.preset_bouncy_detail
    }
