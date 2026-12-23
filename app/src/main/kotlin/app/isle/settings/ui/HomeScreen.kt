package app.isle.settings.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import app.isle.IsleGraph
import app.isle.R
import app.isle.events.LiveUpdates
import app.isle.onboarding.Access
import app.isle.settings.IsleSettings

@Composable
internal fun HomeScreen(graph: IsleGraph, access: Access, settings: IsleSettings, update: Update, open: (NavKey) -> Unit) {
    val touring by graph.demo.touring.collectAsStateWithLifecycle()
    val stage = rememberPreviewStage(settings)
    val context = LocalContext.current
    val hasLiveUpdates = remember(context) { LiveUpdates.isSupported(context) }

    SettingsPage(title = stringResource(R.string.app_name), onBack = null) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                IslandPreview(stage, settings, stringResource(R.string.preview_description))
                Choices(
                    options = PreviewScene.entries,
                    selected = stage.scene,
                    label = { stringResource(it.label) },
                    onSelect = stage::play,
                )
            }
        }
        noticeFor(access)?.let { notice ->
            item {
                val scheme = MaterialTheme.colorScheme
                Banner(
                    title = stringResource(notice.title),
                    text = stringResource(notice.text),
                    container = if (notice.isProblem) scheme.errorContainer else scheme.secondaryContainer,
                    content = if (notice.isProblem) scheme.onErrorContainer else scheme.onSecondaryContainer,
                ) {
                    Button(onClick = { open(AccessPage) }) { Text(stringResource(R.string.home_finish_setup)) }
                }
            }
        }
        item {
            Group {
                toggle(
                    title = stringResource(R.string.home_switch),
                    checked = settings.enabled,
                    onChange = { on -> update { it.copy(enabled = on) } },
                    icon = R.drawable.ic_near_me,
                )
                toggle(
                    title = stringResource(R.string.home_demo),
                    checked = touring,
                    onChange = { on -> if (on) graph.demo.startTour() else graph.demo.stopAll() },
                    detail = stringResource(R.string.home_demo_detail),
                    icon = R.drawable.ic_play_arrow,
                    enabled = access.accessibility && settings.enabled,
                )
            }
        }
        item {
            Group(stringResource(R.string.home_group_island)) {
                link(stringResource(R.string.look_title), { open(LookPage) }, stringResource(R.string.look_detail)) { RowIcon(R.drawable.ic_palette) }
                link(stringResource(R.string.motion_title), { open(MotionPage) }, stringResource(R.string.motion_detail)) { RowIcon(R.drawable.ic_animation) }
                link(stringResource(R.string.gestures_title), { open(GesturesPage) }, stringResource(R.string.gestures_detail)) { RowIcon(R.drawable.ic_touch_app) }
                link(stringResource(R.string.scroll_title), { open(ScrollPage) }, stringResource(R.string.scroll_detail)) { RowIcon(R.drawable.ic_vertical_align_top) }
            }
        }
        item {
            Group(stringResource(R.string.home_group_content)) {
                link(stringResource(R.string.activities_title), { open(ActivitiesPage) }, stringResource(R.string.activities_detail)) { RowIcon(R.drawable.ic_view_agenda) }
                link(stringResource(R.string.popups_title), { open(PopupsPage) }, stringResource(R.string.popups_detail)) { RowIcon(R.drawable.ic_notifications) }
                if (hasLiveUpdates) {
                    link(stringResource(R.string.live_title), { open(LiveUpdatesPage) }, stringResource(R.string.live_detail)) { RowIcon(R.drawable.ic_timelapse) }
                }
                link(stringResource(R.string.apps_title), { open(AppsPage) }, stringResource(R.string.apps_detail)) { RowIcon(R.drawable.ic_apps) }
                link(stringResource(R.string.visibility_title), { open(VisibilityPage) }, stringResource(R.string.visibility_detail)) { RowIcon(R.drawable.ic_visibility_off) }
            }
        }
        item {
            Group(stringResource(R.string.home_group_more)) {
                link(stringResource(R.string.demo_title), { open(DemoPage) }, stringResource(R.string.demo_detail)) { RowIcon(R.drawable.ic_science) }
                link(stringResource(R.string.access_title), { open(AccessPage) }, stringResource(R.string.access_detail)) { RowIcon(R.drawable.ic_accessibility_new) }
                link(stringResource(R.string.privacy_title), { open(PrivacyPage) }, stringResource(R.string.privacy_detail)) { RowIcon(R.drawable.ic_shield) }
            }
        }
    }
}

private class Notice(@StringRes val title: Int, @StringRes val text: Int, val isProblem: Boolean)

/** Only a missing island is a problem. Going without notifications is a choice. */
private fun noticeFor(access: Access): Notice? = when {
    !access.accessibility -> Notice(R.string.home_off_title, R.string.home_off_text, isProblem = true)
    access.isStuck -> Notice(R.string.home_stuck_title, R.string.home_stuck_text, isProblem = true)
    !access.notifications -> Notice(R.string.home_partial_title, R.string.home_partial_text, isProblem = false)
    else -> null
}

internal val PreviewScene.label: Int
    get() = when (this) {
        PreviewScene.EMPTY -> R.string.scene_empty
        PreviewScene.MUSIC -> R.string.scene_music
        PreviewScene.TWO -> R.string.scene_two
        PreviewScene.CARD -> R.string.scene_card
        PreviewScene.ALERT -> R.string.scene_alert
    }
