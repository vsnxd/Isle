package app.isle.settings.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.isle.R
import app.isle.overlay.content.AccentMode
import app.isle.settings.IsleSettings
import app.isle.settings.Placement
import kotlin.math.roundToInt

/** Position, size and colours, with the result in view all the time. */
@Composable
internal fun LookScreen(settings: IsleSettings, update: Update, onBack: () -> Unit) {
    val stage = rememberPreviewStage(settings, PreviewScene.EMPTY)
    val facts = rememberDisplayFacts()
    val key = facts.signature
    val placement = settings.placements[key] ?: Placement()
    fun place(next: Placement) = update {
        it.copy(placements = if (next == Placement()) it.placements - key else it.placements + (key to next))
    }

    SettingsPage(
        title = stringResource(R.string.look_title),
        onBack = onBack,
        pinned = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                IslandPreview(stage, settings, stringResource(R.string.preview_description), height = 184.dp)
                Choices(
                    listOf(PreviewScene.EMPTY, PreviewScene.MUSIC, PreviewScene.TWO, PreviewScene.CARD),
                    stage.scene, { stringResource(it.label) }, stage::play,
                )
            }
        },
    ) {
        item {
            Note(
                stringResource(
                    if (facts.topCutout != null) R.string.look_camera_found else R.string.look_camera_missing,
                ),
            )
        }
        item {
            Group(stringResource(R.string.look_position)) {
                slider(
                    stringResource(R.string.look_x), placement.x, -60f..60f, 0.5f, { offset(it) },
                    { place(placement.copy(x = it)) },
                )
                slider(
                    stringResource(R.string.look_y), placement.y, -16f..40f, 0.5f, { offset(it) },
                    { place(placement.copy(y = it)) },
                )
            }
        }
        item {
            Group(stringResource(R.string.look_size)) {
                slider(
                    stringResource(R.string.look_diameter), placement.size, -8f..24f, 1f, { offset(it) },
                    { place(placement.copy(size = it)) },
                )
            }
        }
        if (placement != Placement()) {
            item { OutlinedButton(onClick = { place(Placement()) }) { Text(stringResource(R.string.look_reset)) } }
        }
        item {
            Group(stringResource(R.string.outline_title)) {
                OutlineRows(settings.look.outline) { next -> update { it.copy(look = it.look.copy(outline = next)) } }
            }
        }
        if (settings.look.outline.enabled && settings.look.outline.style.moves) {
            item { Note(stringResource(R.string.outline_battery)) }
        }
        item {
            Group(stringResource(R.string.look_colour)) {
                for (mode in AccentMode.entries) {
                    choice(
                        title = stringResource(mode.title),
                        selected = settings.look.accent == mode,
                        onSelect = { update { it.copy(look = it.look.copy(accent = mode)) } },
                        detail = stringResource(mode.detail),
                    )
                }
            }
        }
        item {
            Group {
                toggle(
                    title = stringResource(R.string.look_keyline),
                    checked = settings.look.keyline,
                    onChange = { on -> update { it.copy(look = it.look.copy(keyline = on)) } },
                    detail = stringResource(R.string.look_keyline_detail),
                )
            }
        }
        if (settings.placements.size > 1) {
            item { Note(pluralStringResource(R.plurals.look_displays, settings.placements.size, settings.placements.size)) }
        }
    }
}

private fun offset(value: Float): String {
    val rounded = (value * 10).roundToInt() / 10f
    val number = if (rounded % 1f == 0f) rounded.roundToInt().toString() else rounded.toString()
    return (if (rounded > 0) "+$number" else number.replace('-', '−')) + " dp"
}

private val AccentMode.title: Int
    get() = when (this) {
        AccentMode.FROM_CONTENT -> R.string.accent_content
        AccentMode.DYNAMIC -> R.string.accent_dynamic
        AccentMode.WHITE -> R.string.accent_white
    }

private val AccentMode.detail: Int
    get() = when (this) {
        AccentMode.FROM_CONTENT -> R.string.accent_content_detail
        AccentMode.DYNAMIC -> R.string.accent_dynamic_detail
        AccentMode.WHITE -> R.string.accent_white_detail
    }
