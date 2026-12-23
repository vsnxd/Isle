package app.isle.settings.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import app.isle.R
import app.isle.settings.IsleSettings
import app.isle.settings.Visibility

/** When the island should not be there. */
@Composable
internal fun VisibilityScreen(settings: IsleSettings, update: Update, onBack: () -> Unit, openApps: () -> Unit) {
    val rules = settings.visibility
    fun change(next: Visibility) = update { it.copy(visibility = next) }

    SettingsPage(title = stringResource(R.string.visibility_title), onBack = onBack) {
        item {
            Group(stringResource(R.string.visibility_group)) {
                toggle(
                    stringResource(R.string.visibility_fullscreen), rules.hideInFullscreen,
                    { change(rules.copy(hideInFullscreen = it)) }, stringResource(R.string.visibility_fullscreen_detail),
                )
                toggle(
                    stringResource(R.string.visibility_games), rules.hideInGames,
                    { change(rules.copy(hideInGames = it)) }, stringResource(R.string.visibility_games_detail),
                )
                toggle(
                    stringResource(R.string.visibility_lock), rules.hideOnLockScreen,
                    { change(rules.copy(hideOnLockScreen = it)) }, stringResource(R.string.visibility_lock_detail),
                )
                toggle(
                    stringResource(R.string.visibility_landscape), rules.hideInLandscape,
                    { change(rules.copy(hideInLandscape = it)) }, stringResource(R.string.visibility_landscape_detail),
                )
            }
        }
        item {
            Group {
                link(
                    stringResource(R.string.visibility_apps), openApps, stringResource(R.string.visibility_apps_detail),
                    leading = { RowIcon(R.drawable.ic_apps) },
                )
            }
        }
    }
}
