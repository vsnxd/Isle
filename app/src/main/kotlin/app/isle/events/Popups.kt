package app.isle.events

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.Settings
import app.isle.settings.IsleSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch

/**
 * Holds back Android's own pop-ups while the island shows them.
 *
 * Android has a single switch for all pop-ups. Turning it takes a permission that only ADB can grant. The
 * switch outlives this process, so pop-ups are held back only while the island is really there to show
 * them, and come back for fullscreen apps, on the lock screen and whenever a service stops.
 */
class Popups(private val context: Context, private val scope: CoroutineScope) {

    private val mutableAllowed = MutableStateFlow(readAllowed())
    val allowed: StateFlow<Boolean> = mutableAllowed.asStateFlow()

    /** True while a pop-up would not appear unless the island shows it. */
    var isHolding = false
        private set
    private var wasWanted = false

    /** @param canShow whether the island could show an alert at this moment */
    fun start(settings: Flow<IsleSettings?>, canShow: Flow<Boolean>) {
        scope.launch {
            combine(settings.filterNotNull(), canShow, allowed) { current, ready, may ->
                (current.activities.replacePopups && may) to ready
            }.distinctUntilChanged().collect { (isWanted, ready) -> apply(isWanted, ready) }
        }
    }

    /** Nobody announces that a permission was granted through ADB. */
    fun check() {
        mutableAllowed.value = readAllowed()
    }

    private fun readAllowed() =
        context.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED

    private fun apply(isWanted: Boolean, ready: Boolean) {
        val hold = isWanted && ready
        // Somebody who never chose this keeps whatever the phone is set to.
        if (isWanted || wasWanted) write(!hold)
        isHolding = hold
        wasWanted = isWanted
    }

    private fun write(shows: Boolean) {
        try {
            Settings.Global.putInt(context.contentResolver, HEADS_UP, if (shows) 1 else 0)
        } catch (_: SecurityException) {
            check()
        }
    }

    companion object {
        /** Settings.Global.HEADS_UP_NOTIFICATIONS_ENABLED, which is not part of the SDK. */
        private const val HEADS_UP = "heads_up_notifications_enabled"

        fun grantCommand(packageName: String) = "adb shell pm grant $packageName ${Manifest.permission.WRITE_SECURE_SETTINGS}"
    }
}
