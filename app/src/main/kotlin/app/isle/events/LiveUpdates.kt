package app.isle.events

import android.annotation.SuppressLint
import android.app.AppOpsManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.annotation.RequiresApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.Collator

/** An app that may show live updates. */
data class LiveUpdateApp(val packageName: String, val label: String, val uid: Int)

/**
 * Finds out which apps may put a live update beside the clock, where it repeats what the island shows.
 *
 * Android has one switch per app for this and lets nobody but the person turn it: in the system settings,
 * or through ADB. So Isle only reads it and leads there. The notification itself keeps coming either way.
 */
object LiveUpdates {
    /** Manifest.permission.POST_PROMOTED_NOTIFICATIONS, which is newer than the versions Isle runs on. */
    private const val PERMISSION = "android.permission.POST_PROMOTED_NOTIFICATIONS"
    private const val OPERATION = "android:post_promoted_notifications"
    private const val SHELL_NAME = "POST_PROMOTED_NOTIFICATIONS"

    /** Whether this phone knows live updates at all. They came with an update of Android 16. */
    fun isSupported(context: Context): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA && try {
        context.packageManager.getPermissionInfo(PERMISSION, 0)
        true
    } catch (_: PackageManager.NameNotFoundException) {
        false
    }

    /** All apps that ask for live updates, by name. */
    @SuppressLint("QueryPermissionsNeeded") // Apps that can be launched are enough, and the manifest asks for those.
    suspend fun find(context: Context): List<LiveUpdateApp> = withContext(Dispatchers.IO) {
        context.packageManager.getInstalledPackages(PackageManager.GET_PERMISSIONS)
            .filter { it.packageName != context.packageName && it.asks() }
            .mapNotNull { found ->
                found.applicationInfo?.let { LiveUpdateApp(found.packageName, AppInfo.label(context, found.packageName), it.uid) }
            }
            .sortedWith(compareBy(Collator.getInstance()) { it.label })
    }

    private fun PackageInfo.asks() = requestedPermissions?.contains(PERMISSION) == true

    /** Packages out of [apps] whose live updates Android shows at the moment. */
    suspend fun shown(context: Context, apps: List<LiveUpdateApp>): Set<String> = withContext(Dispatchers.IO) {
        val operations = context.getSystemService(AppOpsManager::class.java)
        apps.filter { app ->
            when (operations.checkOpNoThrow(OPERATION, app.uid, app.packageName)) {
                AppOpsManager.MODE_ALLOWED, AppOpsManager.MODE_DEFAULT -> true
                else -> false
            }
        }.mapTo(HashSet()) { it.packageName }
    }

    /** The page of the system settings with the switch for one app. */
    @RequiresApi(Build.VERSION_CODES.BAKLAVA)
    fun settingsFor(packageName: String): Intent = Intent(Settings.ACTION_APP_NOTIFICATION_PROMOTION_SETTINGS)
        .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)

    /**
     * One line for a computer that turns the switch of all [packages]. The mode belongs to the user id of an
     * app; set for the package alone, it would have no effect.
     */
    fun command(packages: List<String>, show: Boolean): String {
        val mode = if (show) "allow" else "ignore"
        return packages.joinToString("; ", "adb shell \"", "\"") { "appops set --uid $it $SHELL_NAME $mode" }
    }
}
