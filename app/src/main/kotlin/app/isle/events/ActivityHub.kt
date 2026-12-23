package app.isle.events

import app.isle.core.ActivityCommand
import app.isle.core.ActivityContent
import app.isle.core.Card
import app.isle.core.IslandEvent
import app.isle.core.IslandState
import app.isle.core.IslandStore
import app.isle.core.LiveActivity
import app.isle.core.isBrief
import app.isle.core.mainActivity
import app.isle.settings.IsleSettings
import app.isle.settings.Source
import kotlinx.coroutines.flow.first

/** Something that puts activities into the island and carries out what the person asks of them. */
interface ActivitySource {
    /** First part of every id this source hands out. */
    val prefix: String

    fun perform(activityId: String, command: ActivityCommand)
}

/**
 * The single way into the island's state machine for everything that happens on the device, and the
 * single way back for the person's commands. Main thread only.
 */
class ActivityHub(private val store: IslandStore, private val settings: () -> IsleSettings) {

    private val sources = HashMap<String, ActivitySource>()

    /** Latest version of everything a source currently offers, including what settings hold back. */
    private val offered = LinkedHashMap<String, LiveActivity>()

    /** Whether Android's own pop-ups are held back at the moment. */
    var replacesPopups: () -> Boolean = { false }

    fun register(source: ActivitySource) {
        sources[source.prefix] = source
    }

    fun post(activity: LiveActivity) {
        offered[activity.id] = activity
        if (allows(activity)) store.dispatch(IslandEvent.Posted(activity))
    }

    /** Updates an activity where it is on screen already, without drawing attention to it. */
    fun refresh(activity: LiveActivity) {
        if (activity.id !in offered) return
        offered[activity.id] = activity
        if (store.model.value.state.mainActivity?.id == activity.id && allows(activity)) {
            store.dispatch(IslandEvent.Posted(activity))
        }
    }

    fun remove(id: String) {
        offered.remove(id)
        store.dispatch(IslandEvent.Removed(id))
    }

    fun removeAll(prefix: String) {
        offered.keys.filter { it.startsWith("$prefix:") }.forEach(::remove)
    }

    /** Closes the card of an activity that has done its job, for instance once a reply was sent. */
    fun finish(id: String) {
        offered.remove(id)
        if (store.model.value.state.mainActivity?.id == id) store.dispatch(IslandEvent.Collapse)
        store.dispatch(IslandEvent.Removed(id))
    }

    val showsQuickActions: Boolean
        get() = (store.model.value.state as? IslandState.Expanded)?.card == Card.QuickActions

    /** Waits while the person has the card of this activity open. */
    suspend fun awaitClosed(id: String) {
        store.model.first { it.state !is IslandState.Expanded || it.state.mainActivity?.id != id }
    }

    operator fun get(id: String): LiveActivity? = offered[id]

    fun perform(activityId: String, command: ActivityCommand) {
        sources[activityId.substringBefore(':')]?.perform(activityId, command)
    }

    /** Settings changed: take back what is no longer wanted and bring in what now is. */
    fun reconsider() {
        for (activity in offered.values.toList()) {
            val shown = store.model.value.queue[activity.id] != null
            when {
                !allows(activity) -> store.dispatch(IslandEvent.Removed(activity.id))
                !shown && !activity.isBrief -> store.dispatch(IslandEvent.Posted(activity))
            }
        }
    }

    private fun allows(activity: LiveActivity): Boolean {
        if (activity.id.startsWith("${DemoDirector.PREFIX}:")) return true
        val current = settings()
        if (current.ruleFor(activity.packageName).muted) return false
        // With Android's pop-ups held back, a message that is left out here would not appear at all.
        return activity.source in current.activities.sources || activity.content is ActivityContent.Message && replacesPopups()
    }
}

val LiveActivity.source: Source
    get() = when (content) {
        is ActivityContent.Call -> Source.CALLS
        is ActivityContent.Timer -> Source.TIMERS
        is ActivityContent.Navigation -> Source.NAVIGATION
        is ActivityContent.Media -> Source.MEDIA
        is ActivityContent.Progress -> Source.PROGRESS
        is ActivityContent.Message -> Source.MESSAGES
        is ActivityContent.System -> Source.SYSTEM
    }
