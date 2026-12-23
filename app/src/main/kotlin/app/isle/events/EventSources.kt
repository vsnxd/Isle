package app.isle.events

import android.content.ComponentName
import android.content.Context
import android.service.notification.NotificationListenerService
import android.service.notification.NotificationListenerService.RankingMap
import android.service.notification.StatusBarNotification
import app.isle.settings.IsleSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Starts and stops everything that feeds the island. As long as there is no island to feed, nothing
 * is read and nothing runs.
 */
class EventSources(
    context: Context,
    scope: CoroutineScope,
    hub: ActivityHub,
    art: ArtStore,
    toggles: DeviceToggles,
    settings: () -> IsleSettings,
) {
    val clocks = ClockReader(context)

    private val component = ComponentName(context, IsleNotificationListener::class.java)
    private val intents = PendingIntents(context)
    private val media = MediaMonitor(context, scope, hub, art, intents)
    private val notifications = NotificationFeed(context, scope, hub, art, clocks, intents, media::onNotification)
    private val system = SystemMonitor(context, scope, hub, toggles, intents, settings)

    private var listener: NotificationListenerService? = null
    private var overlayRunning = false

    private val mutableConnected = MutableStateFlow(false)

    /** True while Android passes notifications on to Isle. */
    val listenerConnected: StateFlow<Boolean> = mutableConnected.asStateFlow()

    init {
        listOf(media, notifications, system).forEach(hub::register)
    }

    fun onOverlay(running: Boolean) {
        if (running == overlayRunning) return
        overlayRunning = running
        if (running) system.start() else system.stop()
        connect()
    }

    fun onListener(service: NotificationListenerService?) {
        if (service === listener) return
        listener = service
        mutableConnected.value = service != null
        connect()
    }

    fun onPosted(sbn: StatusBarNotification, ranking: RankingMap) = notifications.onPosted(sbn, ranking)

    fun onRemoved(sbn: StatusBarNotification) = notifications.onRemoved(sbn)

    private fun connect() {
        val service = listener?.takeIf { overlayRunning }
        notifications.stop()
        media.stop()
        if (service != null) {
            notifications.start(service)
            media.start(component)
        }
    }
}
