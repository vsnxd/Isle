package app.isle.settings.ui

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.isle.R
import app.isle.events.AppInfo
import app.isle.settings.AppRule
import app.isle.settings.IsleSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.Collator

private class InstalledApp(val packageName: String, val label: String)

/** Exceptions for single apps. Those that have any come first. */
@Composable
internal fun AppRulesScreen(settings: IsleSettings, update: Update, onBack: () -> Unit) {
    val context = LocalContext.current
    val apps by produceState<List<InstalledApp>?>(null, context) { value = loadApps(context) }
    val icons = remember { HashMap<String, ImageBitmap>() }
    val query = rememberTextFieldState()
    var editing by remember { mutableStateOf<InstalledApp?>(null) }

    val rules = settings.appRules
    // Read once, so that an app does not jump to the top while its sheet is still open.
    val ruled = remember(apps) { rules.keys }
    val found = remember(apps, query.text.toString()) {
        apps.orEmpty().filter { it.label.contains(query.text.trim(), ignoreCase = true) }
            .sortedByDescending { it.packageName in ruled }
    }

    SettingsPage(
        title = stringResource(R.string.apps_title),
        onBack = onBack,
        spacing = ListItemDefaults.SegmentedGap,
        pinned = {
            OutlinedTextField(
                state = query,
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text(stringResource(R.string.apps_search)) },
                leadingIcon = { Icon(painterResource(R.drawable.ic_search), contentDescription = null) },
                lineLimits = TextFieldLineLimits.SingleLine,
                shape = CircleShape,
            )
        },
    ) {
        if (apps != null && found.isEmpty()) item { Note(stringResource(R.string.apps_none)) }
        itemsIndexed(found, key = { _, app -> app.packageName }) { index, app ->
            SegmentedListItem(
                onClick = { editing = app },
                shapes = ListItemDefaults.segmentedShapes(index, found.size),
                leadingContent = { AppIcon(app.packageName, icons) },
                supportingContent = rules[app.packageName]?.let { rule -> { Text(summary(rule), color = MaterialTheme.colorScheme.primary) } },
                colors = ListItemDefaults.segmentedColors(containerColor = MaterialTheme.colorScheme.surfaceBright),
            ) { Text(app.label) }
        }
    }

    editing?.let { app ->
        RuleSheet(app, settings.ruleFor(app.packageName), { rule -> update { it.withRule(app.packageName, rule) } }) { editing = null }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RuleSheet(app: InstalledApp, rule: AppRule, onChange: (AppRule) -> Unit, onClose: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onClose) {
        Column(Modifier.padding(horizontal = 16.dp).navigationBarsPadding().padding(bottom = 16.dp)) {
            Text(
                app.label,
                Modifier.padding(start = 16.dp, bottom = 12.dp).semantics { heading() },
                style = MaterialTheme.typography.headlineSmall,
            )
            Group {
                toggle(
                    stringResource(R.string.rule_hide), rule.hideIsland,
                    { onChange(rule.copy(hideIsland = it)) }, stringResource(R.string.rule_hide_detail),
                )
                toggle(
                    stringResource(R.string.rule_mute), rule.muted,
                    { onChange(rule.copy(muted = it)) }, stringResource(R.string.rule_mute_detail),
                )
                toggle(
                    stringResource(R.string.rule_scroll), rule.noScroll,
                    { onChange(rule.copy(noScroll = it)) }, stringResource(R.string.rule_scroll_detail),
                )
            }
        }
    }
}

@Composable
private fun summary(rule: AppRule): String = listOfNotNull(
    stringResource(R.string.rule_hide_short).takeIf { rule.hideIsland },
    stringResource(R.string.rule_mute_short).takeIf { rule.muted },
    stringResource(R.string.rule_scroll_short).takeIf { rule.noScroll },
).joinToString(" · ")

@Composable
internal fun AppIcon(packageName: String, cache: MutableMap<String, ImageBitmap>) {
    val context = LocalContext.current
    // Forgotten along with the app, or a row that moves up would keep the picture of the one before.
    var icon by remember(packageName) { mutableStateOf(cache[packageName]) }
    LaunchedEffect(packageName) {
        if (icon == null) {
            icon = withContext(Dispatchers.IO) { AppInfo.icon(context, packageName, ICON_PX) }?.asImageBitmap()
                ?.also { cache[packageName] = it }
        }
    }
    Box(Modifier.size(40.dp)) {
        val image = icon
        if (image == null) Box(Modifier.size(40.dp).background(MaterialTheme.colorScheme.surfaceContainerHighest, CircleShape))
        else Image(image, contentDescription = null, Modifier.size(40.dp))
    }
}

private suspend fun loadApps(context: Context): List<InstalledApp> = withContext(Dispatchers.IO) {
    val packages: PackageManager = context.packageManager
    val launchable = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    packages.queryIntentActivities(launchable, 0)
        .map { it.activityInfo.packageName }
        .distinct()
        .filter { it != context.packageName }
        .map { InstalledApp(it, AppInfo.label(context, it)) }
        .sortedWith(compareBy(Collator.getInstance()) { it.label })
}

private const val ICON_PX = 128
