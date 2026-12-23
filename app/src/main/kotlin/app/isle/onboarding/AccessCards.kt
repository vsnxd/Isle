package app.isle.onboarding

import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.isle.Errand
import app.isle.IsleGraph
import app.isle.R
import app.isle.settings.ui.StatusPill

@Composable
private fun AccessCard(title: String, status: @Composable () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Surface(Modifier.fillMaxWidth(), RoundedCornerShape(28.dp), MaterialTheme.colorScheme.surfaceBright) {
        Column(
            Modifier.padding(20.dp).animateContentSize(MaterialTheme.motionScheme.defaultSpatialSpec()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                status()
            }
            content()
        }
    }
}

private enum class Status(@StringRes val label: Int, val isGood: Boolean) {
    OFF(R.string.status_off, false),
    STARTING(R.string.status_starting, true),
    ON(R.string.status_on, true),
    STOPPED(R.string.status_stopped, false),
}

/** Says how it stands, and speaks up when that changes. */
@Composable
private fun LiveStatus(status: Status) {
    AnimatedContent(status, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, label = "status") {
        StatusPill(stringResource(it.label), good = it.isGood)
    }
}

@Composable
private fun Body(text: String) =
    Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)

@Composable
private fun Points(vararg texts: Int) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        for (text in texts) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(
                    painterResource(R.drawable.ic_check), contentDescription = null,
                    Modifier.padding(top = 1.dp).size(18.dp), tint = MaterialTheme.colorScheme.primary,
                )
                Text(stringResource(text), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

/**
 * The disclosure for the accessibility service, and after an explicit yes the way to switch it on.
 * There is no path to the system's switch that leads around the disclosure.
 */
@Composable
fun AccessibilityAccess(
    graph: IsleGraph,
    access: Access,
    hasConsent: Boolean,
    onConsent: () -> Unit,
) {
    val context = LocalContext.current
    // Once agreed to, it makes room for the next step but stays within reach.
    var showsDisclosure by rememberSaveable(hasConsent) { mutableStateOf(!hasConsent) }
    val status = when {
        access.islandRunning -> Status.ON
        access.isStuck -> Status.STOPPED
        access.accessibility -> Status.STARTING
        else -> Status.OFF
    }
    val switchOn = {
        graph.errand = Errand.ACCESSIBILITY
        SystemScreens.accessibility(context)
    }
    AccessCard(stringResource(R.string.a11y_title), { LiveStatus(status) }) {
        AnimatedVisibility(showsDisclosure) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.a11y_disclosure), style = MaterialTheme.typography.bodyMedium)
                Points(R.string.a11y_draw, R.string.a11y_windows, R.string.a11y_scroll, R.string.a11y_actions)
                Promise(R.string.a11y_promise)
            }
        }
        when {
            access.isStuck -> {
                Text(stringResource(R.string.a11y_stuck), style = MaterialTheme.typography.bodyMedium)
                Button(onClick = switchOn) { Text(stringResource(R.string.open_settings)) }
            }
            access.accessibility -> {
                Body(stringResource(if (access.islandRunning) R.string.a11y_on else R.string.a11y_starting))
                OutlinedButton(onClick = { SystemScreens.accessibility(context) }) { Text(stringResource(R.string.open_settings)) }
            }
            !hasConsent -> Button(onClick = onConsent) { Text(stringResource(R.string.a11y_agree)) }
            else -> {
                Text(stringResource(R.string.a11y_steps), style = MaterialTheme.typography.bodyMedium)
                Button(onClick = switchOn) { Text(stringResource(R.string.a11y_open)) }
                RestrictedHelp()
            }
        }
        if (hasConsent) {
            TextButton(onClick = { showsDisclosure = !showsDisclosure }) {
                Text(stringResource(if (showsDisclosure) R.string.a11y_hide_details else R.string.a11y_show_details))
            }
        }
    }
}

@Composable
private fun Promise(text: Int) {
    Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.secondaryContainer) {
        Text(stringResource(text), Modifier.padding(14.dp), style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
fun NotificationAccess(graph: IsleGraph, access: Access) {
    val context = LocalContext.current
    val status = when {
        !access.notifications -> Status.OFF
        // Without the island nobody listens, and that is not this access's fault.
        access.listenerRunning || !access.islandRunning -> Status.ON
        else -> Status.STARTING
    }
    AccessCard(stringResource(R.string.ntf_title), { LiveStatus(status) }) {
        Text(stringResource(R.string.ntf_why), style = MaterialTheme.typography.bodyMedium)
        Points(R.string.ntf_live, R.string.ntf_media, R.string.ntf_buttons)
        Promise(R.string.ntf_promise)
        val open = {
            graph.errand = Errand.NOTIFICATIONS.takeUnless { access.notifications }
            SystemScreens.notificationAccess(context)
        }
        if (access.notifications) {
            OutlinedButton(onClick = open) { Text(stringResource(R.string.open_settings)) }
        } else {
            Button(onClick = open) { Text(stringResource(R.string.ntf_open)) }
            RestrictedHelp()
        }
    }
}

@Composable
fun BatteryHelp(access: Access) {
    val context = LocalContext.current
    AccessCard(
        stringResource(R.string.battery_title),
        { if (access.isBackgroundRestricted) StatusPill(stringResource(R.string.status_restricted), good = false) },
    ) {
        Text(stringResource(R.string.battery_why), style = MaterialTheme.typography.bodyMedium)
        Text(stringResource(PhoneMaker.current.steps), style = MaterialTheme.typography.bodyMedium)
        Body(stringResource(R.string.battery_hint))
        FilledTonalButton(onClick = { SystemScreens.appInfo(context) }) { Text(stringResource(R.string.battery_open)) }
    }
}

/** Android's extra hurdle for apps that did not come from a store. */
@Composable
private fun RestrictedHelp() {
    if (!mayBeRestricted) return
    val context = LocalContext.current
    var isOpen by rememberSaveable { mutableStateOf(false) }
    TextButton(onClick = { isOpen = !isOpen }) { Text(stringResource(R.string.restricted_title)) }
    AnimatedVisibility(isOpen) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Body(stringResource(R.string.restricted_text))
            OutlinedButton(onClick = { SystemScreens.appInfo(context) }) { Text(stringResource(R.string.restricted_open)) }
        }
    }
}
