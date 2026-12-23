package app.isle.onboarding

import android.app.ActivityManager
import android.app.NotificationManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.database.ContentObserver
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.isle.IsleGraph
import app.isle.events.IsleNotificationListener
import app.isle.overlay.IsleAccessibilityService
import kotlinx.coroutines.delay

/** What Isle has been allowed to do, and whether it is really happening. */
data class Access(
    val accessibility: Boolean,
    /** The service is connected and draws. Android can take a moment after the switch. */
    val islandRunning: Boolean,
    /** Switched on for a while, and still not running. Happens on Android 11 after a forced stop. */
    val isStuck: Boolean,
    val notifications: Boolean,
    val listenerRunning: Boolean,
    /** Set by the person or by the phone's battery manager. */
    val isBackgroundRestricted: Boolean,
)

/** Always up to date: looks again whenever a switch changes, a service starts or the app comes back. */
@Composable
fun rememberAccess(graph: IsleGraph): Access {
    val context = LocalContext.current
    val islandRunning by graph.overlayRunning.collectAsStateWithLifecycle()
    val listenerRunning by graph.events.listenerConnected.collectAsStateWithLifecycle()
    var looks by remember { mutableIntStateOf(0) }

    LifecycleResumeEffect(Unit) {
        looks++
        onPauseOrDispose {}
    }
    DisposableEffect(context) {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                looks++
            }
        }
        val uri = Settings.Secure.getUriFor(Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
        context.contentResolver.registerContentObserver(uri, false, observer)
        onDispose { context.contentResolver.unregisterContentObserver(observer) }
    }
    val access = remember(looks, islandRunning, listenerRunning) { readAccess(context, islandRunning, listenerRunning) }
    val isStuck by produceState(false, access.accessibility, islandRunning) {
        value = false
        if (access.accessibility && !islandRunning) {
            delay(PATIENCE_MS)
            value = true
        }
    }
    return access.copy(isStuck = isStuck)
}

private const val PATIENCE_MS = 3_000L

private fun readAccess(context: Context, islandRunning: Boolean, listenerRunning: Boolean): Access {
    val service = ComponentName(context, IsleAccessibilityService::class.java)
    val listener = ComponentName(context, IsleNotificationListener::class.java)
    // The switch itself. AccessibilityManager only knows about services that are running.
    val enabled = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
        .orEmpty().split(':')
    return Access(
        accessibility = islandRunning || enabled.any { ComponentName.unflattenFromString(it) == service },
        islandRunning = islandRunning,
        isStuck = false,
        notifications = context.getSystemService(NotificationManager::class.java).isNotificationListenerAccessGranted(listener),
        listenerRunning = listenerRunning,
        isBackgroundRestricted = context.getSystemService(ActivityManager::class.java).isBackgroundRestricted,
    )
}

/** The system screens where access is given. Isle can only open them, never flip a switch itself. */
internal object SystemScreens {

    fun accessibility(context: Context) = open(context, Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))

    fun notificationAccess(context: Context) = open(
        context,
        Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).putExtra(
            Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
            ComponentName(context, IsleNotificationListener::class.java).flattenToString(),
        ),
        fallback = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS),
    )

    fun appInfo(context: Context) = open(
        context,
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)),
    )

    private fun open(context: Context, intent: Intent, fallback: Intent = Intent(Settings.ACTION_SETTINGS)) {
        try {
            context.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            context.startActivity(fallback)
        }
    }
}

/** From Android 13 on, apps installed from a file need an extra step before they get this access. */
internal val mayBeRestricted: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
