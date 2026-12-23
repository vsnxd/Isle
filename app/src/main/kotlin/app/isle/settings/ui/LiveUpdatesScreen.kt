package app.isle.settings.ui

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.isle.R
import app.isle.events.LiveUpdateApp
import app.isle.events.LiveUpdates
import app.isle.onboarding.Access
import kotlinx.coroutines.delay

private class Found(val shown: List<LiveUpdateApp>, val hidden: List<LiveUpdateApp>)

/** Which apps show their live updates beside the clock as well, and the way to each switch. */
@Composable
internal fun LiveUpdatesScreen(access: Access, onBack: () -> Unit) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val icons = remember { HashMap<String, ImageBitmap>() }
    var found by remember { mutableStateOf<Found?>(null) }
    LaunchedEffect(lifecycle, context) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            val apps = LiveUpdates.find(context)
            // Nobody announces a change, and it may come from a computer while the page is open.
            while (true) {
                val on = LiveUpdates.shown(context, apps)
                val (shown, hidden) = apps.partition { it.packageName in on }
                if (found?.shown != shown || found?.hidden != hidden) found = Found(shown, hidden)
                delay(CHECK_MS)
            }
        }
    }

    SettingsPage(title = stringResource(R.string.live_title), onBack = onBack) {
        item { Note(stringResource(R.string.live_intro)) }
        if (!access.notifications) item { Note(stringResource(R.string.live_needs_access)) }
        val apps = found ?: return@SettingsPage
        if (apps.shown.isEmpty() && apps.hidden.isEmpty()) item { Note(stringResource(R.string.live_none)) }
        if (apps.shown.isNotEmpty()) item(key = "shown") { Apps(R.string.live_group_shown, R.string.live_on, apps.shown, icons) }
        if (apps.hidden.isNotEmpty()) item(key = "hidden") { Apps(R.string.live_group_hidden, R.string.live_off, apps.hidden, icons) }
        if (apps.shown.isNotEmpty()) {
            item(key = "off") {
                CommandCard(
                    stringResource(R.string.live_all_off), stringResource(R.string.live_all_off_text),
                    LiveUpdates.command(apps.shown.map { it.packageName }, show = false),
                )
            }
        }
        if (apps.hidden.isNotEmpty()) {
            item(key = "on") {
                CommandCard(
                    stringResource(R.string.live_all_on), stringResource(R.string.live_all_on_text),
                    LiveUpdates.command(apps.hidden.map { it.packageName }, show = true),
                )
            }
        }
        item { Note(stringResource(R.string.live_details)) }
    }
}

@Composable
private fun Apps(title: Int, state: Int, apps: List<LiveUpdateApp>, icons: MutableMap<String, ImageBitmap>) {
    val context = LocalContext.current
    Group(stringResource(title)) {
        for (app in apps) {
            link(app.label, { openSwitch(context, app.packageName) }, value = stringResource(state)) { AppIcon(app.packageName, icons) }
        }
    }
}

@SuppressLint("NewApi") // The page only opens where live updates exist.
private fun openSwitch(context: Context, packageName: String) = try {
    context.startActivity(LiveUpdates.settingsFor(packageName))
} catch (_: ActivityNotFoundException) {
    // The switch is on the general page as well, only further down.
    context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
}

private const val CHECK_MS = 1_000L
