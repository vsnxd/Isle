package app.isle.settings.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import app.isle.R
import app.isle.core.ActivityTier
import app.isle.settings.Activities
import app.isle.settings.Alert
import app.isle.settings.IsleSettings
import app.isle.settings.Source
import kotlin.math.roundToInt

/** What may appear in the island, and what comes first when there is a lot going on. */
@Composable
internal fun ActivitiesScreen(settings: IsleSettings, update: Update, onBack: () -> Unit) {
    val activities = settings.activities
    fun change(next: Activities) = update { it.copy(activities = next) }

    SettingsPage(title = stringResource(R.string.activities_title), onBack = onBack) {
        item {
            Group(stringResource(R.string.activities_show)) {
                for (source in Source.entries) {
                    toggle(
                        title = stringResource(source.title),
                        checked = source in activities.sources,
                        onChange = { on -> change(activities.copy(sources = activities.sources.with(source, on))) },
                        detail = stringResource(source.detail),
                        icon = source.icon,
                    )
                }
            }
        }
        if (Source.SYSTEM in activities.sources) {
            item {
                Group(stringResource(R.string.activities_alerts)) {
                    for (alert in Alert.entries) {
                        toggle(
                            title = stringResource(alert.title),
                            checked = alert in activities.alerts,
                            onChange = { on -> change(activities.copy(alerts = activities.alerts.with(alert, on))) },
                            icon = alert.icon,
                        )
                    }
                }
            }
        }
        item {
            Group(stringResource(R.string.several_title)) {
                choice(
                    stringResource(R.string.several_bubble), activities.split && !activities.stacked,
                    { change(activities.copy(split = true, stacked = false)) }, stringResource(R.string.several_bubble_detail),
                )
                choice(
                    stringResource(R.string.several_stack), activities.split && activities.stacked,
                    { change(activities.copy(split = true, stacked = true)) }, stringResource(R.string.several_stack_detail),
                )
                choice(
                    stringResource(R.string.several_one), !activities.split,
                    { change(activities.copy(split = false)) }, stringResource(R.string.several_one_detail),
                )
            }
        }
        item {
            Group(stringResource(R.string.activities_priority)) {
                row { PriorityList(ActivityTier.sanitise(activities.order)) { change(activities.copy(order = it)) } }
            }
        }
        item { Note(stringResource(R.string.activities_priority_note)) }
    }
}

private fun <T> Set<T>.with(item: T, on: Boolean): Set<T> = if (on) this + item else this - item

/** Rows that can be dragged by their handle, or moved with TalkBack actions. */
@Composable
private fun PriorityList(stored: List<ActivityTier>, onChange: (List<ActivityTier>) -> Unit) {
    // One state for good. The handles hold on to it for as long as they are on screen.
    var order by remember { mutableStateOf(stored) }
    var dragged by remember { mutableStateOf<ActivityTier?>(null) }
    var dragY by remember { mutableFloatStateOf(0f) }
    val save by rememberUpdatedState(onChange)
    val saved by rememberUpdatedState(stored)
    LaunchedEffect(stored) { if (dragged == null) order = stored }
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    val rowHeight = 64.dp * density.fontScale.coerceIn(1f, 1.6f)
    val pitch = rowHeight + ListItemDefaults.SegmentedGap
    val pitchPx = with(density) { pitch.toPx() }

    fun move(tier: ActivityTier, to: Int) {
        order = (order - tier).toMutableList().apply { add(to.coerceIn(0, size), tier) }
    }

    Box(Modifier.fillMaxWidth().height(pitch * order.size)) {
        for (tier in ActivityTier.entries) {
            key(tier) {
                val index = order.indexOf(tier)
                val isDragged = dragged == tier
                val top by animateFloatAsState(
                    targetValue = if (isDragged) dragY else index * pitchPx,
                    animationSpec = if (isDragged) snap() else MaterialTheme.motionScheme.fastSpatialSpec(),
                    label = "row",
                )
                val lift by animateFloatAsState(
                    if (isDragged) 1f else 0f, MaterialTheme.motionScheme.fastSpatialSpec(), label = "lift",
                )
                val upText = stringResource(R.string.move_up)
                val downText = stringResource(R.string.move_down)
                val place = stringResource(R.string.place_in_list, index + 1, order.size)
                Surface(
                    Modifier
                        .zIndex(if (isDragged) 1f else 0f)
                        .offset { IntOffset(0, top.roundToInt()) }
                        .graphicsLayer {
                            scaleX = 1f + 0.03f * lift
                            scaleY = 1f + 0.03f * lift
                            shadowElevation = 10.dp.toPx() * lift
                            shape = RoundedCornerShape(20.dp)
                        }
                        .fillMaxWidth()
                        .height(rowHeight)
                        .semantics(mergeDescendants = true) {
                            stateDescription = place
                            customActions = buildList {
                                if (index > 0) add(CustomAccessibilityAction(upText) { move(tier, index - 1); save(order); true })
                                if (index < order.lastIndex) add(CustomAccessibilityAction(downText) { move(tier, index + 1); save(order); true })
                            }
                        },
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surfaceBright,
                ) {
                    Row(Modifier.padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        RowIcon(tier.icon)
                        Text(
                            stringResource(tier.title),
                            Modifier.weight(1f).padding(horizontal = 16.dp),
                            style = MaterialTheme.typography.bodyLarge,
                            maxLines = 1,
                        )
                        Box(
                            Modifier.size(width = 64.dp, height = rowHeight).pointerInput(tier) {
                                detectVerticalDragGestures(
                                    onDragStart = {
                                        dragY = order.indexOf(tier) * pitchPx
                                        dragged = tier
                                        haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
                                    },
                                    onDragEnd = {
                                        dragged = null
                                        save(order)
                                    },
                                    onDragCancel = {
                                        dragged = null
                                        order = saved
                                    },
                                ) { change, amount ->
                                    change.consume()
                                    dragY = (dragY + amount).coerceIn(-pitchPx * 0.3f, pitchPx * (order.size - 0.7f))
                                    val slot = (dragY / pitchPx).roundToInt().coerceIn(0, order.lastIndex)
                                    if (slot != order.indexOf(tier)) {
                                        move(tier, slot)
                                        haptics.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
                                    }
                                }
                            },
                            Alignment.Center,
                        ) {
                            Icon(
                                painterResource(R.drawable.ic_drag_indicator), contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

private val Source.title: Int
    get() = when (this) {
        Source.CALLS -> R.string.source_calls
        Source.TIMERS -> R.string.source_timers
        Source.NAVIGATION -> R.string.source_navigation
        Source.MEDIA -> R.string.source_media
        Source.PROGRESS -> R.string.source_progress
        Source.MESSAGES -> R.string.source_messages
        Source.SYSTEM -> R.string.source_system
    }

private val Source.detail: Int
    get() = when (this) {
        Source.CALLS -> R.string.source_calls_detail
        Source.TIMERS -> R.string.source_timers_detail
        Source.NAVIGATION -> R.string.source_navigation_detail
        Source.MEDIA -> R.string.source_media_detail
        Source.PROGRESS -> R.string.source_progress_detail
        Source.MESSAGES -> R.string.source_messages_detail
        Source.SYSTEM -> R.string.source_system_detail
    }

private val Source.icon: Int
    get() = when (this) {
        Source.CALLS -> R.drawable.ic_call
        Source.TIMERS -> R.drawable.ic_timer
        Source.NAVIGATION -> R.drawable.ic_navigation
        Source.MEDIA -> R.drawable.ic_music_note
        Source.PROGRESS -> R.drawable.ic_local_shipping
        Source.MESSAGES -> R.drawable.ic_chat_bubble
        Source.SYSTEM -> R.drawable.ic_bolt
    }

private val Alert.title: Int
    get() = when (this) {
        Alert.CHARGING -> R.string.alert_charging
        Alert.LOW_BATTERY -> R.string.alert_low_battery
        Alert.BLUETOOTH -> R.string.alert_bluetooth
        Alert.RINGER -> R.string.alert_ringer
        Alert.FLASHLIGHT -> R.string.action_flashlight
    }

private val Alert.icon: Int
    get() = when (this) {
        Alert.CHARGING -> R.drawable.ic_bolt
        Alert.LOW_BATTERY -> R.drawable.ic_battery_alert
        Alert.BLUETOOTH -> R.drawable.ic_headphones
        Alert.RINGER -> R.drawable.ic_volume_up
        Alert.FLASHLIGHT -> R.drawable.ic_flashlight_on
    }

private val ActivityTier.title: Int
    get() = when (this) {
        ActivityTier.CALL -> R.string.source_calls
        ActivityTier.TIMER -> R.string.source_timers
        ActivityTier.NAVIGATION -> R.string.source_navigation
        ActivityTier.MEDIA -> R.string.source_media
        ActivityTier.NOTIFICATION -> R.string.tier_notifications
        ActivityTier.SYSTEM -> R.string.source_system
    }

private val ActivityTier.icon: Int
    get() = when (this) {
        ActivityTier.CALL -> R.drawable.ic_call
        ActivityTier.TIMER -> R.drawable.ic_timer
        ActivityTier.NAVIGATION -> R.drawable.ic_navigation
        ActivityTier.MEDIA -> R.drawable.ic_music_note
        ActivityTier.NOTIFICATION -> R.drawable.ic_notifications
        ActivityTier.SYSTEM -> R.drawable.ic_bolt
    }
