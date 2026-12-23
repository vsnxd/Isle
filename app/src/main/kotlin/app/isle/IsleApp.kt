package app.isle

import android.app.Application
import android.content.Context
import android.content.Intent
import android.view.accessibility.AccessibilityManager
import app.isle.core.IslandStore
import app.isle.events.ActivityHub
import app.isle.events.ArtStore
import app.isle.events.DemoDirector
import app.isle.events.DeviceToggles
import app.isle.events.EventSources
import app.isle.events.Popups
import app.isle.settings.IsleSettings
import app.isle.settings.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

class IsleApp : Application() {
    val graph: IsleGraph by lazy { IsleGraph(this) }
}

/**
 * The few objects shared by the activity and the two services, which all live in one process.
 * Built by hand, because a dependency injection framework would outweigh them.
 */
class IsleGraph(context: Context) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val settings = SettingsRepository(context, scope)
    val store = IslandStore(scope, timeToRead = context.getSystemService(AccessibilityManager::class.java)::timeToRead)
    val art = ArtStore()
    val toggles = DeviceToggles(context)
    val hub = ActivityHub(store) { settings.settings.value ?: IsleSettings() }
    val demo = DemoDirector(context, hub, art, scope).also(hub::register)
    val events = EventSources(context, scope, hub, art, toggles) { settings.settings.value ?: IsleSettings() }

    /** True while the accessibility service is connected and the island can be drawn. */
    val overlayRunning = MutableStateFlow(false)

    val popups = Popups(context, scope).also { popups ->
        hub.replacesPopups = popups::isHolding
        val isVisible = store.model.map { it.blockers.isEmpty() }.distinctUntilChanged()
        popups.start(settings.settings, combine(overlayRunning, events.listenerConnected, isVisible) { a, b, c -> a && b && c })
    }

    /** Set while the person is in the system settings on behalf of Isle. */
    var errand: Errand? = null
}

/** What somebody went to the system settings for. */
enum class Errand { ACCESSIBILITY, NOTIFICATIONS }

/** Android's "Time to take action" setting, which is meant for people who need longer to read or react. */
private fun AccessibilityManager.timeToRead(wanted: Long): Long = getRecommendedTimeoutMillis(
    wanted.toInt(),
    AccessibilityManager.FLAG_CONTENT_TEXT or AccessibilityManager.FLAG_CONTENT_CONTROLS,
).toLong()

/** Brings the person back from the system settings, provided [done] is what they went there for. */
fun Context.returnFrom(done: Errand) {
    if (isleGraph.errand != done) return
    isleGraph.errand = null
    startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

val Context.isleGraph: IsleGraph get() = (applicationContext as IsleApp).graph
