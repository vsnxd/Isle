package app.isle.overlay.content

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.isle.R
import app.isle.core.ActionLabel
import app.isle.core.ActivityCommand
import app.isle.core.ActivityContent
import app.isle.core.LiveActivity
import app.isle.core.SystemAlert
import app.isle.design.IslandType
import app.isle.gestures.IslandAction
import app.isle.overlay.scene.CardInsets
import app.isle.overlay.scene.HeaderPlacement
import app.isle.overlay.scene.IslandDimens
import app.isle.overlay.scene.IslandSceneController
import app.isle.overlay.scene.LocalHeroTop
import kotlin.math.roundToInt

/** Full card, or the short [banner] version shown while peeking. */
@Composable
fun ActivityCard(activity: LiveActivity, banner: Boolean, insets: CardInsets) {
    when (val content = activity.content) {
        is ActivityContent.Media -> MediaCard(activity, content, insets)
        is ActivityContent.Call -> CallCard(activity, content, insets)
        is ActivityContent.Timer -> TimerCard(activity, content, insets)
        is ActivityContent.Navigation -> NavigationCard(activity, content, insets)
        is ActivityContent.Progress -> ProgressCard(activity, content, insets)
        is ActivityContent.Message ->
            if (banner) MessageBanner(activity, content, insets) else MessageCard(activity, content, insets)
        is ActivityContent.System -> SystemCard(activity, content.alert, insets)
    }
}

// region Shared pieces

/**
 * First row of every card: room for the hero, text that starts below the camera, and something on
 * the right, all on one centre line.
 */
@Composable
private fun CardHeader(
    insets: CardInsets,
    banner: Boolean = false,
    /** Puts [trailing] next to the first line of text instead of the middle. */
    trailingOnTextLine: Boolean = false,
    /** Makes the hero a button that opens the app. The picture itself is drawn on top of all content. */
    onHeroClick: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    text: @Composable ColumnScope.() -> Unit,
) {
    val hero = if (banner) IslandSceneController.BANNER_HERO_DP.dp else IslandDimens.CardHero
    val label = stringResource(R.string.action_open_app)
    val report = LocalHeroTop.current
    Layout(
        modifier = Modifier.fillMaxWidth().padding(horizontal = IslandDimens.CardPadding),
        content = {
            Spacer(
                Modifier.size(hero).then(
                    if (onHeroClick == null) Modifier
                    else Modifier
                        .clickable(interactionSource = null, indication = null, role = Role.Button, onClick = onHeroClick)
                        .semantics { contentDescription = label },
                ),
            )
            Column(content = text)
            Box { trailing?.invoke() }
        },
    ) { (picture, words, side), constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val picturePlaced = picture.measure(loose)
        val sidePlaced = side.measure(loose)
        val sideGap = if (sidePlaced.width > 0) 10.dp.roundToPx() else 0
        val textStart = picturePlaced.width + 14.dp.roundToPx()
        val textWidth = (constraints.maxWidth - textStart - sideGap - sidePlaced.width).coerceAtLeast(0)
        val wordsPlaced = words.measure(loose.copy(maxWidth = textWidth))
        val at = HeaderPlacement.of(
            insets, picturePlaced.height.toFloat(), wordsPlaced.height.toFloat(), sidePlaced.height.toFloat(),
        )
        report(at.hero)
        layout(constraints.maxWidth, at.height.roundToInt()) {
            picturePlaced.placeRelative(0, at.hero.roundToInt())
            wordsPlaced.placeRelative(textStart, at.text.roundToInt())
            val sideTop = if (trailingOnTextLine) at.text else at.trailing
            sidePlaced.placeRelative(constraints.maxWidth - sidePlaced.width, sideTop.roundToInt())
        }
    }
}

@Composable
private fun CardTitle(text: String, style: TextStyle = IslandType.Title, color: Color = IslandColors.Text) {
    Text(
        text = text,
        modifier = Modifier.semantics { heading() }.basicMarquee(iterations = 1),
        color = color,
        style = style,
        maxLines = 1,
    )
}

@Composable
private fun CardDetail(text: String, maxLines: Int = 1, color: Color = IslandColors.Muted) {
    if (text.isBlank()) return
    Text(text, color = color, style = IslandType.Body, maxLines = maxLines, overflow = TextOverflow.Ellipsis)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ActionRow(activity: LiveActivity, actions: List<ActionLabel>, modifier: Modifier = Modifier) {
    if (actions.isEmpty()) return
    val perform = LocalIslandEnvironment.current.perform
    FlowRow(
        modifier.fillMaxWidth().padding(horizontal = IslandDimens.CardPadding - 2.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        for (action in actions.take(3)) {
            IslandTextButton(action.title, onClick = { perform(activity.id, ActivityCommand.Press(action.index)) })
        }
    }
}

// endregion

@Composable
private fun MediaCard(activity: LiveActivity, media: ActivityContent.Media, insets: CardInsets) {
    val environment = LocalIslandEnvironment.current
    val accent = environment.accentOf(activity)
    fun send(command: ActivityCommand) = environment.perform(activity.id, command)

    Column(Modifier.padding(bottom = 14.dp)) {
        val openApp = {
            environment.tick()
            environment.collapse()
            send(ActivityCommand.Open)
        }
        CardHeader(insets, onHeroClick = openApp, trailing = {
            Waveform(media.isPlaying, accent, width = 30.dp, height = 26.dp)
        }) {
            CardTitle(media.title.ifBlank { activity.appName })
            CardDetail(media.artist)
        }
        if (media.playhead.durationMs > 0) {
            SeekBar(
                playhead = media.playhead,
                playing = media.isPlaying,
                canSeek = media.canSeek,
                color = accent,
                onSeek = { send(ActivityCommand.SeekTo(it)) },
                modifier = Modifier.padding(horizontal = 20.dp),
            )
        } else {
            Spacer(Modifier.height(10.dp))
        }
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(18.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IslandIconButton(
                R.drawable.ic_skip_previous, stringResource(R.string.action_previous),
                onClick = { send(ActivityCommand.SkipPrevious) },
                size = 50.dp, iconSize = 32.dp, container = Color.Transparent, enabled = media.canSkipBack,
            )
            IslandIconButton(
                if (media.isPlaying) R.drawable.ic_pause else R.drawable.ic_play_arrow,
                stringResource(if (media.isPlaying) R.string.media_pause else R.string.media_play),
                onClick = { send(ActivityCommand.PlayPause) },
                size = 60.dp, iconSize = 36.dp, container = accent, tint = Color.Black,
            )
            IslandIconButton(
                R.drawable.ic_skip_next, stringResource(R.string.action_next),
                onClick = { send(ActivityCommand.SkipNext) },
                size = 50.dp, iconSize = 32.dp, container = Color.Transparent, enabled = media.canSkipForward,
            )
        }
    }
}

@Composable
private fun CallCard(activity: LiveActivity, call: ActivityContent.Call, insets: CardInsets) {
    val environment = LocalIslandEnvironment.current
    val ringing = call.phase == ActivityContent.Call.Phase.RINGING
    fun send(command: ActivityCommand) = environment.perform(activity.id, command)

    Box(Modifier.padding(bottom = 18.dp)) {
        CardHeader(insets, trailing = {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (ringing) {
                    if (call.canDecline) {
                        IslandIconButton(
                            R.drawable.ic_call_end, stringResource(R.string.call_decline),
                            onClick = { send(ActivityCommand.Decline) },
                            size = 52.dp, container = IslandColors.DeclineRed,
                        )
                    }
                    if (call.canAnswer) {
                        IslandIconButton(
                            if (call.isVideo) R.drawable.ic_videocam else R.drawable.ic_call,
                            stringResource(R.string.call_answer),
                            onClick = { send(ActivityCommand.Answer) },
                            size = 52.dp, container = IslandColors.AnswerGreen,
                        )
                    }
                } else if (call.canHangUp) {
                    IslandIconButton(
                        R.drawable.ic_call_end, stringResource(R.string.call_hang_up),
                        onClick = { send(ActivityCommand.HangUp) },
                        size = 52.dp, container = IslandColors.DeclineRed,
                    )
                }
            }
        }) {
            val clock = call.clock
            if (!ringing && clock != null) RollingClock(clock, IslandType.Label, IslandColors.Green)
            else CardDetail(call.detail ?: stringResource(if (ringing) R.string.call_incoming else R.string.call_ongoing))
            CardTitle(call.caller)
        }
    }
}

@Composable
private fun TimerCard(activity: LiveActivity, timer: ActivityContent.Timer, insets: CardInsets) {
    val accent = LocalIslandEnvironment.current.accentOf(activity)
    Column(Modifier.padding(bottom = if (timer.actions.isEmpty()) 18.dp else 12.dp)) {
        CardHeader(insets) {
            CardDetail(timer.label)
            if (timer.isFinished) CardTitle(stringResource(R.string.timer_done), IslandType.Display, accent)
            else RollingClock(timer.clock, IslandType.Display, accent)
        }
        ActionRow(activity, timer.actions, Modifier.padding(top = 8.dp))
    }
}

@Composable
private fun NavigationCard(activity: LiveActivity, navigation: ActivityContent.Navigation, insets: CardInsets) {
    val accent = LocalIslandEnvironment.current.accentOf(activity)
    Column(Modifier.padding(bottom = if (navigation.actions.isEmpty()) 18.dp else 12.dp)) {
        CardHeader(insets) {
            if (navigation.distance.isNotBlank()) CardTitle(navigation.distance, IslandType.Display.copy(fontSize = IslandType.Title.fontSize * 1.45f), accent)
            CardDetail(navigation.instruction, maxLines = 2, color = IslandColors.Text)
            navigation.eta?.let { CardDetail(it) }
        }
        ActionRow(activity, navigation.actions, Modifier.padding(top = 8.dp))
    }
}

@Composable
private fun ProgressCard(activity: LiveActivity, progress: ActivityContent.Progress, insets: CardInsets) {
    val accent = LocalIslandEnvironment.current.accentOf(activity)
    Column(Modifier.padding(bottom = if (progress.actions.isEmpty()) 20.dp else 12.dp)) {
        CardHeader(insets, trailingOnTextLine = true, trailing = progress.status?.let { status ->
            { RollingText(status, IslandType.Title, accent) }
        }) {
            CardTitle(progress.title)
            CardDetail(progress.detail, maxLines = 2)
        }
        progress.fraction?.let { fraction ->
            SegmentedBar(
                fraction, progress.segments, accent,
                Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 14.dp),
            )
        }
        ActionRow(activity, progress.actions, Modifier.padding(top = 10.dp))
    }
}

/** A journey bar. Finished segments are solid and the gap between segments stays visible. */
@Composable
private fun SegmentedBar(fraction: Float, segments: List<Float>, accent: Color, modifier: Modifier) {
    val filled by animateFloatAsState(
        targetValue = fraction.coerceIn(0f, 1f),
        animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
        label = "journey",
    )
    Canvas(modifier.height(9.dp)) {
        val parts = segments.filter { it > 0f }.ifEmpty { listOf(1f) }
        val total = parts.sum()
        val gap = 4.dp.toPx()
        val usable = size.width - gap * (parts.size - 1)
        val radius = CornerRadius(size.height / 2f)
        var left = 0f
        var done = 0f
        for (part in parts) {
            val share = part / total
            val width = usable * share
            drawRoundRect(IslandColors.Faint, Offset(left, 0f), Size(width, size.height), radius)
            val portion = ((filled - done) / share).coerceIn(0f, 1f)
            if (portion > 0f) {
                drawRoundRect(accent, Offset(left, 0f), Size((width * portion).coerceAtLeast(size.height), size.height), radius)
            }
            left += width + gap
            done += share
        }
    }
}

@Composable
private fun messageText(message: ActivityContent.Message): String {
    val environment = LocalIslandEnvironment.current
    return when {
        environment.hideMessages -> stringResource(R.string.message_locked)
        message.isRedacted -> stringResource(R.string.message_redacted)
        else -> message.text
    }
}

@Composable
private fun messageTitle(activity: LiveActivity, message: ActivityContent.Message): String =
    if (LocalIslandEnvironment.current.hideMessages) activity.appName else message.sender

@Composable
private fun MessageBanner(activity: LiveActivity, message: ActivityContent.Message, insets: CardInsets) {
    Box(Modifier.padding(bottom = 14.dp)) {
        CardHeader(insets, banner = true) {
            CardTitle(messageTitle(activity, message))
            CardDetail(messageText(message), maxLines = 2)
        }
    }
}

@Composable
private fun MessageCard(activity: LiveActivity, message: ActivityContent.Message, insets: CardInsets) {
    val environment = LocalIslandEnvironment.current
    Column(Modifier.padding(bottom = 14.dp)) {
        CardHeader(insets) {
            val title = messageTitle(activity, message)
            val origin = message.conversation.takeUnless { environment.hideMessages } ?: activity.appName
            CardDetail(origin.takeUnless { it == title }.orEmpty())
            CardTitle(title)
        }
        Text(
            messageText(message),
            Modifier.padding(horizontal = 20.dp).padding(top = 10.dp),
            color = IslandColors.Text,
            style = IslandType.Body,
            maxLines = 7,
            overflow = TextOverflow.Ellipsis,
        )
        val canReply = message.canReply && !environment.hideMessages
        // Kept out here, so that a reply that could not be sent is still there for the next try.
        val draft = rememberTextFieldState()
        AnimatedContent(
            targetState = message.delivery,
            transitionSpec = { (fadeIn() + scaleIn(initialScale = 0.92f)) togetherWith fadeOut() },
            label = "delivery",
        ) { delivery ->
            when (delivery) {
                ActivityContent.Message.Delivery.NONE, ActivityContent.Message.Delivery.FAILED ->
                    if (canReply) {
                        ReplyField(
                            recipient = message.sender,
                            draft = draft,
                            failed = delivery == ActivityContent.Message.Delivery.FAILED,
                            onSend = { environment.perform(activity.id, ActivityCommand.Reply(it)) },
                        )
                    } else {
                        Spacer(Modifier.fillMaxWidth())
                    }
                ActivityContent.Message.Delivery.SENDING -> DeliveryNote(stringResource(R.string.reply_sending), done = false)
                ActivityContent.Message.Delivery.SENT -> DeliveryNote(stringResource(R.string.reply_sent), done = true)
            }
        }
        if (message.delivery == ActivityContent.Message.Delivery.NONE) {
            MessageActions(activity, message)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MessageActions(activity: LiveActivity, message: ActivityContent.Message) {
    val environment = LocalIslandEnvironment.current
    FlowRow(
        Modifier.fillMaxWidth().padding(horizontal = IslandDimens.CardPadding - 2.dp).padding(top = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (!environment.hideMessages) {
            for (action in message.actions.take(2)) {
                IslandTextButton(action.title, onClick = { environment.perform(activity.id, ActivityCommand.Press(action.index)) })
            }
        }
        IslandTextButton(stringResource(R.string.message_clear), onClick = { environment.perform(activity.id, ActivityCommand.Clear) })
    }
}

@Composable
private fun SystemCard(activity: LiveActivity, alert: SystemAlert, insets: CardInsets) {
    val environment = LocalIslandEnvironment.current
    val accent = environment.accentOf(activity)
    fun press(index: Int) = environment.perform(activity.id, ActivityCommand.Press(index))

    Column(Modifier.padding(bottom = 14.dp)) {
        CardHeader(insets) {
            when (alert) {
                is SystemAlert.Charging -> {
                    CardTitle(stringResource(R.string.charging_level, alert.level))
                    CardDetail(alert.minutesToFull?.let { stringResource(R.string.charging_time, it) } ?: stringResource(R.string.alert_charging))
                }
                is SystemAlert.LowBattery -> {
                    CardTitle(stringResource(R.string.battery_left, alert.level))
                    CardDetail(stringResource(R.string.alert_low_battery))
                }
                is SystemAlert.Bluetooth -> {
                    CardTitle(alert.device)
                    CardDetail(stringResource(if (alert.connected) R.string.bt_connected else R.string.bt_disconnected))
                }
                is SystemAlert.Ringer -> {
                    CardTitle(stringResource(alert.mode.label))
                    CardDetail(stringResource(R.string.alert_ringer))
                }
                SystemAlert.Flashlight -> {
                    CardTitle(stringResource(R.string.action_flashlight))
                    CardDetail(stringResource(R.string.flashlight_state))
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 8.dp),
            Arrangement.spacedBy(8.dp),
        ) {
            when (alert) {
                is SystemAlert.LowBattery -> IslandTextButton(stringResource(R.string.battery_saver), { press(0) })
                is SystemAlert.Bluetooth -> IslandTextButton(stringResource(R.string.bt_settings), { press(0) })
                SystemAlert.Flashlight ->
                    IslandTextButton(stringResource(R.string.turn_off), { press(0) }, container = accent, color = Color.Black)
                is SystemAlert.Ringer -> SystemAlert.Ringer.Selectable.forEachIndexed { index, mode ->
                    val selected = mode == alert.mode
                    IslandTextButton(
                        stringResource(mode.label), { press(index) },
                        container = if (selected) IslandColors.Text else IslandColors.Tile,
                        color = if (selected) Color.Black else IslandColors.Text,
                    )
                }
                is SystemAlert.Charging -> Unit
            }
        }
    }
}

/** What a long press on the empty pill opens. */
val QuickActions: List<IslandAction> = listOf(
    IslandAction.FLASHLIGHT, IslandAction.RINGER, IslandAction.SCREENSHOT, IslandAction.LOCK_SCREEN,
    IslandAction.QUICK_SETTINGS, IslandAction.RECENTS, IslandAction.POWER_MENU, IslandAction.ISLE_SETTINGS,
)

@Composable
fun QuickActionsCard(insets: CardInsets) {
    val environment = LocalIslandEnvironment.current
    val top = with(LocalDensity.current) { maxOf(insets.center, insets.start, insets.end).toDp() }
    Column(
        Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = top + 6.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        for (row in QuickActions.chunked(4)) {
            Row(Modifier.fillMaxWidth()) {
                for (action in row) {
                    QuickTile(action, environment, Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun QuickTile(action: IslandAction, environment: IslandEnvironment, modifier: Modifier) {
    val toggles = environment.toggles
    val on = action == IslandAction.FLASHLIGHT && toggles.flashlightOn
    val icon = if (action == IslandAction.RINGER) toggles.ringer.icon else action.icon
    val label = stringResource(if (action == IslandAction.RINGER) toggles.ringer.label else action.label)
    val spoken = if (on) stringResource(R.string.toggle_on, label) else label
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        IslandIconButton(
            icon, spoken,
            onClick = { environment.run(action) },
            size = 54.dp, iconSize = 26.dp,
            container = if (on) IslandColors.Yellow else IslandColors.Tile,
            tint = if (on) Color.Black else IslandColors.Text,
        )
        Text(
            label,
            Modifier.padding(top = 4.dp).fillMaxWidth().clearTextSemantics(),
            color = IslandColors.Muted,
            style = IslandType.Label,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
