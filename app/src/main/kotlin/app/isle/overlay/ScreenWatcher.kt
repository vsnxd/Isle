package app.isle.overlay

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Rect
import android.os.PowerManager
import android.os.SystemClock
import android.view.WindowInsets
import android.view.WindowManager
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityWindowInfo
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Keeps [screen] up to date from events only. Nothing here polls.
 *
 * Only window types, positions and package names are read. The text on screen is never looked at.
 */
internal class ScreenWatcher(
    private val service: AccessibilityService,
    private val scope: CoroutineScope,
) {
    private val mutableScreen = MutableStateFlow(Screen())
    val screen: StateFlow<Screen> = mutableScreen.asStateFlow()

    /** Called when the windows on screen have changed and come to rest. */
    var onSettled: () -> Unit = {}

    private val keyguard = service.getSystemService(KeyguardManager::class.java)
    private val power = service.getSystemService(PowerManager::class.java)
    private val accessibility = service.getSystemService(AccessibilityManager::class.java)
    private var lastDisplay: DisplayFacts? = null
    private var turnedAt = 0L

    /** Since when the status bar has looked different from what [screen] says. */
    private var doubtSince: Long? = null
    private var hasLooked = false
    private val windowChanges =
        MutableSharedFlow<Unit>(replay = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            readPower()
            onWindowsChanged()
        }
    }

    private val exploration = AccessibilityManager.TouchExplorationStateChangeListener(::onExploration)

    fun start() {
        ContextCompat.registerReceiver(
            service,
            receiver,
            IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_USER_PRESENT)
            },
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        accessibility.addTouchExplorationStateChangeListener(exploration)
        onExploration(accessibility.isTouchExplorationEnabled)
        readPower()
        scope.launch {
            // Opening an app sends a burst of events. The last one is what counts.
            windowChanges.collectLatest {
                delay(SETTLE_MS)
                onSettled()
                readWindows()
            }
        }
        onWindowsChanged()
    }

    fun stop() {
        service.unregisterReceiver(receiver)
        accessibility.removeTouchExplorationStateChangeListener(exploration)
    }

    /** Call for every accessibility event about windows. */
    fun onWindowsChanged() {
        windowChanges.tryEmit(Unit)
    }

    fun onDisplay(facts: DisplayFacts) {
        if (facts == lastDisplay) return
        if (lastDisplay != null) turnedAt = SystemClock.uptimeMillis()
        lastDisplay = facts
        mutableScreen.update { it.copy(sideways = facts.isSideways) }
    }

    /** Looks right now instead of waiting for the next event. */
    fun isShadeShowing(): Boolean {
        val display = service.getSystemService(WindowManager::class.java).maximumWindowMetrics.bounds
        val bounds = Rect()
        return service.windows.any { window ->
            window.getBoundsInScreen(bounds)
            window.type == AccessibilityWindowInfo.TYPE_SYSTEM && bounds.top <= 0 && bounds.height() > display.height() / 3
        }
    }

    private fun onExploration(isOn: Boolean) = mutableScreen.update { it.copy(exploredByTouch = isOn) }

    private fun readPower() = mutableScreen.update {
        it.copy(isOn = power.isInteractive, isLocked = keyguard.isKeyguardLocked)
    }

    private suspend fun readWindows() {
        // Asks other apps for their windows and the system about them, all of which can take a moment.
        var seen = withContext(Dispatchers.Default) { inspect() }
        if (hasLooked && seen.statusBar != screen.value.statusBarVisible) {
            // The status bar comes and goes in the list while the phone turns, and on some versions it
            // drops out for a moment when the shade closes. Only what stays that way counts.
            val since = doubtSince ?: SystemClock.uptimeMillis().also { doubtSince = it }
            val patience = if (seen.statusBar) 0L else GONE_MS
            delay(maxOf(since + patience, turnedAt + TURN_MS) - SystemClock.uptimeMillis())
            seen = withContext(Dispatchers.Default) { inspect() }
        }
        doubtSince = null
        hasLooked = true
        mutableScreen.update {
            it.copy(
                isLocked = keyguard.isKeyguardLocked,
                statusBarVisible = seen.statusBar,
                shadeOpen = seen.shade,
                foreground = seen.app?.packageName ?: it.foreground,
                foregroundIsGame = seen.app?.isGame ?: it.foregroundIsGame,
                foregroundIsHome = seen.app?.isHome ?: it.foregroundIsHome,
            )
        }
    }

    private class App(val packageName: String, val isGame: Boolean, val isHome: Boolean)

    private class Seen(val app: App?, val statusBar: Boolean, val shade: Boolean)

    /**
     * Reads the list of windows, and asks the window manager about the status bar as well.
     *
     * Neither is enough alone. The list is meant for screen readers, and which system windows it has and
     * how tall they are depends on the version and the phone. If it lacks the status bar by mistake, the
     * island would never show. So an app only counts as fullscreen when both say so.
     */
    private fun inspect(): Seen {
        val windows = service.windows
        val display = service.getSystemService(WindowManager::class.java).maximumWindowMetrics
        val metrics = display.bounds
        val bar = WindowInsets.Type.statusBars()
        // Just after a rotation these can still be the old ones. The shorter side is always the same.
        val narrowestBar = minOf(metrics.width(), metrics.height()) / 2
        val tallestBar = maxOf(
            STATUS_BAR_MAX_DP * service.resources.displayMetrics.density,
            1.5f * display.windowInsets.getInsetsIgnoringVisibility(bar or WindowInsets.Type.displayCutout()).top,
        )
        val bounds = Rect()
        var statusBar = display.windowInsets.isVisible(bar)
        var shade = false
        for (window in windows) {
            if (window.type != AccessibilityWindowInfo.TYPE_SYSTEM) continue
            window.getBoundsInScreen(bounds)
            if (bounds.top > 0 || bounds.width() < narrowestBar) continue
            // In between are banners, such as the one that explains how to leave fullscreen.
            if (bounds.height() <= tallestBar) statusBar = true
            else if (bounds.height() > metrics.height() / 3 && window.root?.packageName == SYSTEM_UI) shade = true
        }
        // An open shade replaces the status bar in the list, although the app below keeps it.
        val app = windows.filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
            .run { firstOrNull { it.isActive } ?: maxByOrNull { it.area(bounds) } }
        val packageName = app?.root?.packageName?.toString()?.takeUnless { it == SYSTEM_UI }
        return Seen(packageName?.let { App(it, isGame(it), isHome(it)) }, statusBar || shade, shade)
    }

    private fun AccessibilityWindowInfo.area(scratch: Rect): Long {
        getBoundsInScreen(scratch)
        return scratch.width().toLong() * scratch.height()
    }

    private fun isGame(packageName: String): Boolean =
        try {
            service.packageManager.getApplicationInfo(packageName, 0).category == ApplicationInfo.CATEGORY_GAME
        } catch (_: PackageManager.NameNotFoundException) {
            false
        }

    private fun isHome(packageName: String): Boolean {
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val resolved = service.packageManager.resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY)
        return resolved?.activityInfo?.packageName == packageName
    }

    private companion object {
        const val SETTLE_MS = 50L

        /** About as long as the status bar takes to slide away in a fullscreen app. */
        const val GONE_MS = 400L

        /** Longer than the animation of a rotation, which takes about half a second. */
        const val TURN_MS = 900L

        /** Generous for most. Around a large cutout at a small display size, bars can be taller still. */
        const val STATUS_BAR_MAX_DP = 72f
        const val SYSTEM_UI = "com.android.systemui"
    }
}
