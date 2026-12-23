package app.isle.settings.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import app.isle.IsleGraph
import app.isle.R
import app.isle.onboarding.Access
import app.isle.onboarding.AccessibilityAccess
import app.isle.onboarding.BatteryHelp
import app.isle.onboarding.NotificationAccess
import app.isle.settings.IsleSettings

/** What Isle is allowed to do right now, why it asks, and how to change it. */
@Composable
internal fun AccessScreen(graph: IsleGraph, access: Access, settings: IsleSettings, update: Update, onBack: () -> Unit) {
    SettingsPage(title = stringResource(R.string.access_title), onBack = onBack) {
        item {
            AccessibilityAccess(
                graph = graph,
                access = access,
                hasConsent = settings.accessibilityConsent,
                onConsent = { update { it.copy(accessibilityConsent = true) } },
            )
        }
        item { NotificationAccess(graph, access) }
        item { BatteryHelp(access) }
    }
}
