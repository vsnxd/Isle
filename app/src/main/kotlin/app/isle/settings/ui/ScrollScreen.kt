package app.isle.settings.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import app.isle.R
import app.isle.settings.IsleSettings
import app.isle.settings.Scroll
import kotlin.math.roundToInt

/** Tap the status bar, go to the top. */
@Composable
internal fun ScrollScreen(settings: IsleSettings, update: Update, onBack: () -> Unit, openApps: () -> Unit) {
    val scroll = settings.scroll
    val facts = rememberDisplayFacts()
    val barHeight = (facts.statusBarHeight / facts.density).roundToInt().coerceIn(Scroll.StripHeights)
    val excluded = settings.appRules.count { it.value.noScroll }

    SettingsPage(title = stringResource(R.string.scroll_title), onBack = onBack) {
        item { Note(stringResource(R.string.scroll_intro)) }
        item {
            Group {
                toggle(
                    title = stringResource(R.string.scroll_switch),
                    checked = scroll.enabled,
                    onChange = { on -> update { it.copy(scroll = it.scroll.copy(enabled = on)) } },
                    detail = stringResource(R.string.scroll_switch_detail),
                    icon = R.drawable.ic_vertical_align_top,
                )
            }
        }
        item {
            Group(stringResource(R.string.scroll_strip)) {
                toggle(
                    title = stringResource(R.string.scroll_auto),
                    checked = scroll.stripHeight == null,
                    onChange = { auto -> update { it.copy(scroll = it.scroll.copy(stripHeight = if (auto) null else barHeight)) } },
                    detail = stringResource(R.string.scroll_auto_detail, barHeight),
                    enabled = scroll.enabled,
                )
                if (scroll.stripHeight != null) {
                    slider(
                        title = stringResource(R.string.scroll_height),
                        value = scroll.stripHeight.toFloat(),
                        range = Scroll.StripHeights.first.toFloat()..Scroll.StripHeights.last.toFloat(),
                        step = 1f,
                        label = { "${it.roundToInt()} dp" },
                        onChange = { height -> update { it.copy(scroll = it.scroll.copy(stripHeight = height.roundToInt())) } },
                        enabled = scroll.enabled,
                    )
                }
            }
        }
        item {
            Group {
                link(
                    title = stringResource(R.string.scroll_excluded),
                    onClick = openApps,
                    detail = if (excluded == 0) stringResource(R.string.scroll_excluded_none)
                    else pluralStringResource(R.plurals.scroll_excluded_some, excluded, excluded),
                    leading = { RowIcon(R.drawable.ic_apps) },
                )
            }
        }
        item { Note(stringResource(R.string.scroll_details)) }
    }
}
