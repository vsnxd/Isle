package app.isle.overlay

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.content.res.Configuration
import android.view.accessibility.AccessibilityEvent
import app.isle.Errand
import app.isle.isleGraph
import app.isle.returnFrom
import java.io.FileDescriptor
import java.io.PrintWriter

/**
 * The reason Isle can draw above the status bar and be touched there.
 *
 * Android starts the service after a reboot, keeps it alive and restarts it after a crash, so there
 * is no need for a boot receiver, a foreground service or a wakelock.
 */
class IsleAccessibilityService : AccessibilityService() {

    private var overlay: IslandOverlay? = null

    override fun onServiceConnected() {
        build()
        isleGraph.toggles.start()
        isleGraph.events.onOverlay(running = true)
        isleGraph.popups.check()
        isleGraph.overlayRunning.value = true
        returnFrom(Errand.ACCESSIBILITY)
    }

    private fun build() {
        overlay?.stop()
        overlay = IslandOverlay(this, isleGraph, onRebuild = { mainExecutor.execute(::rebuild) }).also { it.start() }
    }

    private fun rebuild() {
        if (overlay != null) build()
    }

    private fun tearDown() {
        overlay?.stop()
        overlay = null
        isleGraph.events.onOverlay(running = false)
        isleGraph.toggles.stop()
        isleGraph.overlayRunning.value = false
    }

    /** Only window events arrive here, see accessibility_service.xml. */
    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        overlay?.onWindowsChanged()
    }

    override fun onInterrupt() = Unit

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        overlay?.onConfigurationChanged()
    }

    /**
     * `adb shell dumpsys activity service app.isle` for bug reports.
     * Prints kinds, counts and sizes. Never titles, names or messages.
     */
    override fun dump(descriptor: FileDescriptor?, writer: PrintWriter, args: Array<out String>?) {
        overlay?.dump(writer) ?: writer.println("Isle: no overlay")
    }

    override fun onUnbind(intent: Intent?): Boolean {
        tearDown()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        tearDown()
        super.onDestroy()
    }
}
