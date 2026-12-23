package app.isle.settings.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import app.isle.IsleGraph
import app.isle.R
import app.isle.events.Popups
import app.isle.onboarding.Access
import app.isle.settings.IsleSettings
import kotlinx.coroutines.delay

/** Lets the island take over from Android's own pop-ups. */
@Composable
internal fun PopupsScreen(graph: IsleGraph, access: Access, settings: IsleSettings, update: Update, onBack: () -> Unit) {
    val allowed by graph.popups.allowed.collectAsStateWithLifecycle()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle, allowed) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            // While the page is open and somebody is typing the command.
            do {
                graph.popups.check()
                delay(CHECK_MS)
            } while (!allowed)
        }
    }
    val isOn = settings.activities.replacePopups

    SettingsPage(title = stringResource(R.string.popups_title), onBack = onBack) {
        item { Note(stringResource(R.string.popups_intro)) }
        item {
            Group {
                toggle(
                    title = stringResource(R.string.popups_switch),
                    checked = isOn && allowed,
                    onChange = { on -> update { it.copy(activities = it.activities.copy(replacePopups = on)) } },
                    detail = stringResource(R.string.popups_switch_detail),
                    icon = R.drawable.ic_notifications,
                    enabled = allowed && access.notifications,
                )
            }
        }
        if (!access.notifications) item { Note(stringResource(R.string.popups_needs_access)) }
        if (!allowed) item {
            CommandCard(
                stringResource(R.string.popups_command_title), stringResource(R.string.popups_command_text),
                Popups.grantCommand(LocalContext.current.packageName),
            )
        }
        item { Note(stringResource(R.string.popups_details)) }
    }
}

private const val CHECK_MS = 1_000L
