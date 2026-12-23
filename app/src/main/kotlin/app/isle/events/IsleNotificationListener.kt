package app.isle.events

import android.content.ComponentName
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import app.isle.Errand
import app.isle.isleGraph
import app.isle.returnFrom

/**
 * Lets Isle see notifications, and through them calls, timers, directions, deliveries and messages.
 * It is also what Android asks for before it lets an app see and control media players.
 *
 * Android binds the service whenever access is granted, also after a reboot.
 */
class IsleNotificationListener : NotificationListenerService() {

    override fun onListenerConnected() {
        isleGraph.events.onListener(this)
        returnFrom(Errand.NOTIFICATIONS)
    }

    override fun onListenerDisconnected() {
        isleGraph.events.onListener(null)
        // Android sometimes lets go of listeners, for instance after an app update. Harmless if access
        // was taken away for good.
        requestRebind(ComponentName(this, javaClass))
    }

    override fun onNotificationPosted(sbn: StatusBarNotification, ranking: RankingMap) =
        isleGraph.events.onPosted(sbn, ranking)

    override fun onNotificationRemoved(sbn: StatusBarNotification) = isleGraph.events.onRemoved(sbn)

    override fun onDestroy() {
        isleGraph.events.onListener(null)
        super.onDestroy()
    }
}
