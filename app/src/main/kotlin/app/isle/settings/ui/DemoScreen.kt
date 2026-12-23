package app.isle.settings.ui

import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.isle.IsleGraph
import app.isle.R
import app.isle.events.DemoDirector.Scene
import app.isle.settings.IsleSettings

/** Every activity with made-up content: in the real island if there is one, in the preview if not. */
@Composable
internal fun DemoScreen(graph: IsleGraph, settings: IsleSettings, onBack: () -> Unit) {
    val running by graph.overlayRunning.collectAsStateWithLifecycle()
    val isReal = running && settings.enabled
    val stage = rememberPreviewStage(settings, PreviewScene.EMPTY)
    val director = if (isReal) graph.demo else stage.demo
    val playing by director.playing.collectAsStateWithLifecycle()
    val touring by director.touring.collectAsStateWithLifecycle()

    SettingsPage(
        title = stringResource(R.string.demo_title),
        onBack = onBack,
        pinned = if (isReal) null else {
            { IslandPreview(stage, settings, stringResource(R.string.preview_description)) }
        },
    ) {
        item {
            Banner(
                title = stringResource(R.string.demo_tour),
                text = stringResource(if (isReal) R.string.demo_real else R.string.demo_preview),
            ) {
                Button(onClick = { if (touring) director.stopAll() else director.startTour() }) {
                    Text(stringResource(if (touring) R.string.demo_tour_stop else R.string.demo_tour_start))
                }
            }
        }
        item {
            Group(stringResource(R.string.demo_ongoing)) {
                for (scene in Scene.entries.filter { it.isOngoing }) {
                    toggle(
                        title = stringResource(scene.title),
                        checked = scene in playing,
                        onChange = { director.toggle(scene) },
                        icon = scene.icon,
                    )
                }
            }
        }
        item {
            Group(stringResource(R.string.demo_alerts)) {
                for (scene in Scene.entries.filterNot { it.isOngoing }) {
                    link(
                        title = stringResource(scene.title),
                        onClick = { director.play(scene) },
                        value = stringResource(R.string.demo_show),
                        leading = { RowIcon(scene.icon) },
                    )
                }
            }
        }
    }
}

private val Scene.isOngoing: Boolean
    get() = this in setOf(Scene.MEDIA, Scene.CALL, Scene.TIMER, Scene.NAVIGATION, Scene.DELIVERY)

private val Scene.title: Int
    get() = when (this) {
        Scene.MEDIA -> R.string.source_media
        Scene.CALL -> R.string.call_incoming
        Scene.TIMER -> R.string.timer_label
        Scene.NAVIGATION -> R.string.source_navigation
        Scene.DELIVERY -> R.string.demo_scene_delivery
        Scene.MESSAGE -> R.string.demo_scene_message
        Scene.CHARGING -> R.string.alert_charging
        Scene.LOW_BATTERY -> R.string.alert_low_battery
        Scene.BLUETOOTH -> R.string.alert_bluetooth
        Scene.RINGER -> R.string.alert_ringer
        Scene.FLASHLIGHT -> R.string.action_flashlight
    }

private val Scene.icon: Int
    get() = when (this) {
        Scene.MEDIA -> R.drawable.ic_music_note
        Scene.CALL -> R.drawable.ic_call
        Scene.TIMER -> R.drawable.ic_timer
        Scene.NAVIGATION -> R.drawable.ic_navigation
        Scene.DELIVERY -> R.drawable.ic_local_shipping
        Scene.MESSAGE -> R.drawable.ic_chat_bubble
        Scene.CHARGING -> R.drawable.ic_bolt
        Scene.LOW_BATTERY -> R.drawable.ic_battery_alert
        Scene.BLUETOOTH -> R.drawable.ic_headphones
        Scene.RINGER -> R.drawable.ic_vibration
        Scene.FLASHLIGHT -> R.drawable.ic_flashlight_on
    }
