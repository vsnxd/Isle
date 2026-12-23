package app.isle.events

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.Chronometer
import android.widget.FrameLayout
import android.widget.RemoteViews
import android.widget.TextView
import androidx.core.view.descendants
import androidx.core.view.isVisible
import kotlinx.coroutines.delay

/**
 * Finds the clock in a notification that brings its own layout, which is how many clock apps show
 * their timers. The layout is built the same way the system does it, read once and thrown away.
 */
class ClockReader(private val context: Context) {

    class Reading(
        /** Monotonic time at which the clock reads zero. */
        val zeroElapsed: Long,
        val countsDown: Boolean,
        /** Null when it could not be found out. */
        val isRunning: Boolean?,
        val label: String?,
    )

    /**
     * Any view of ours in a window. A chronometer has no public way to ask whether it runs, but it
     * reports a tick the moment it appears in a visible window, if it does.
     */
    var stage: ViewGroup? = null

    /** Gives a window that is about to open a moment to get there. */
    suspend fun awaitStage() {
        repeat(STAGE_ATTEMPTS) {
            if (stage?.isOnScreen == true) return
            delay(STAGE_POLL_MS)
        }
    }

    fun read(layout: RemoteViews): Reading? {
        val content = try {
            layout.apply(context, FrameLayout(context))
        } catch (_: RuntimeException) {
            // Another app's layout may refer to anything, including things that no longer exist.
            return null
        }
        val views = sequenceOf(content) + ((content as? ViewGroup)?.descendants ?: emptySequence())
        val clock = views.filterIsInstance<Chronometer>().firstOrNull { it.isVisible } ?: return null
        val label = views.filterIsInstance<TextView>()
            .firstOrNull { it !== clock && it.isVisible && !it.text.isNullOrBlank() }
        return Reading(clock.base, clock.isCountDown, isRunning(content, clock), label?.text?.toString()?.trim())
    }

    private fun isRunning(content: View, clock: Chronometer): Boolean? {
        val stage = stage?.takeIf { it.isOnScreen } ?: return null
        var ticked = false
        clock.setOnChronometerTickListener { ticked = true }
        // Added and removed within the same frame, so nothing of it is ever drawn.
        stage.addView(content, ViewGroup.LayoutParams(1, 1))
        stage.removeView(content)
        clock.onChronometerTickListener = null
        return ticked
    }

    private val View.isOnScreen: Boolean get() = isShown && windowVisibility == View.VISIBLE

    private companion object {
        const val STAGE_ATTEMPTS = 30
        const val STAGE_POLL_MS = 50L
    }
}
