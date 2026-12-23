package app.isle.settings.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.isle.R

@Composable
internal fun PrivacyScreen(onBack: () -> Unit) {
    var showsLicence by remember { mutableStateOf(false) }

    SettingsPage(title = stringResource(R.string.privacy_title), onBack = onBack) {
        item { Banner(stringResource(R.string.privacy_head), stringResource(R.string.privacy_text)) }
        item {
            Group {
                for ((title, text) in Statements) {
                    panel {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(stringResource(title), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
                            Text(
                                stringResource(text),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }
                }
            }
        }
        item {
            Group(stringResource(R.string.licences)) {
                link(stringResource(R.string.licence_font), { showsLicence = true }, stringResource(R.string.licence_font_detail))
                panel {
                    Text(stringResource(R.string.licence_libraries), style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
    if (showsLicence) LicenceSheet { showsLicence = false }
}

private val Statements = listOf(
    R.string.privacy_screen to R.string.privacy_screen_text,
    R.string.privacy_notifications to R.string.privacy_notifications_text,
    R.string.privacy_storage to R.string.privacy_storage_text,
    R.string.privacy_permissions to R.string.privacy_permissions_text,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LicenceSheet(onClose: () -> Unit) {
    val resources = LocalResources.current
    val text = remember(resources) { resources.openRawResource(R.raw.ofl).bufferedReader().use { it.readText() } }
    ModalBottomSheet(onDismissRequest = onClose) {
        Text(
            text,
            Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).navigationBarsPadding(),
            style = MaterialTheme.typography.bodySmall,
        )
    }
}
