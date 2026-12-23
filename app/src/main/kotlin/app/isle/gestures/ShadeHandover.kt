package app.isle.gestures

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.PointF
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock

/**
 * Deals with something Android does since version 12: when a finger starts in the status bar and
 * moves down quickly, the system takes the touch away from whichever window had it and hands it to
 * the status bar, so that the notification shade can follow the finger.
 *
 * That is exactly right for a gesture that opens the shade, so those wait for it. For any other
 * downward gesture the finger has to be taken back, or the shade would open on top of the island.
 */
internal class ShadeHandover(
    private val service: AccessibilityService,
    private val isShadeShowing: () -> Boolean,
    /** Where a touch reaches the status bar itself, past all of Isle's windows. */
    private val barePoint: () -> PointF,
) {

    private val handler = Handler(Looper.getMainLooper())

    /** While the tap that frees the finger is on its way, Isle's windows must not react to it. */
    val isTakingBack: Boolean get() = SystemClock.uptimeMillis() < deafUntil
    private var deafUntil = 0L

    /** Whether the system may still claim a finger that has been down for [heldMs]. */
    fun mayClaim(heldMs: Long): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && heldMs < CLAIM_WINDOW_MS

    /** Tells a claimed finger from a touch that was cancelled for some other reason. */
    fun wasClaimed(dy: Float, density: Float): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && dy > MIN_CLAIM_DP * density

    /** Ends the finger's gesture for everyone, the status bar included, and then runs [then]. */
    fun takeBack(then: () -> Unit = {}) = freeFinger {
        then()
        makeSure(isShowing = false) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE)
            }
        }
    }

    /** The same for a gesture that opens the shade by command instead of with the finger. */
    fun takeBackAndOpen(open: () -> Unit) = freeFinger {
        open()
        makeSure(isShowing = true, open)
    }

    /**
     * Makes sure a claimed finger does open the shade.
     *
     * Not every version follows through: some take the finger and then nothing happens. If no shade
     * has appeared after a moment, the finger is taken back and [open] opens it by command.
     */
    fun followUp(open: () -> Unit) {
        handler.postDelayed({ if (!isShadeShowing()) takeBackAndOpen(open) }, FOLLOW_UP_MS)
    }

    /**
     * A gesture made by an accessibility service cancels the one in progress. The shortest one there
     * is will do: a tap of one millisecond.
     *
     * It has to be on the status bar. Since version 14 the shade misses the start of a claimed touch
     * and answers its cancellation by opening all the way. The tap stops that before it can be seen.
     */
    private fun freeFinger(then: () -> Unit) {
        val point = barePoint()
        val tap = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(Path().apply { moveTo(point.x, point.y) }, 0L, 1L))
            .build()
        // News of the tap may reach Isle's windows a moment after the news that it was sent. The shade
        // needs a moment as well: until it has finished closing, it loses any command to open.
        fun finish() = handler.postDelayed({
            deafUntil = 0L
            then()
        }, SETTLE_MS)
        val callback = object : AccessibilityService.GestureResultCallback() {
            override fun onCompleted(description: GestureDescription?) {
                finish()
            }

            override fun onCancelled(description: GestureDescription?) {
                finish()
            }
        }
        deafUntil = SystemClock.uptimeMillis() + LONGEST_TAP_MS
        if (!service.dispatchGesture(tap, callback, handler)) finish()
    }

    /** On a very busy phone the shade can still get it wrong. One more command puts that right. */
    private fun makeSure(isShowing: Boolean, correct: () -> Unit) {
        handler.postDelayed({ if (isShadeShowing() != isShowing) correct() }, CHECK_MS)
    }

    private companion object {
        /** SystemGesturesPointerEventListener stops looking for swipes after this long. */
        const val CLAIM_WINDOW_MS = 500L

        /** It claims at 24 dp from the first touch, and a drag here begins about 8 dp later. */
        const val MIN_CLAIM_DP = 8f
        const val LONGEST_TAP_MS = 1_000L
        const val SETTLE_MS = 60L
        const val FOLLOW_UP_MS = 110L
        const val CHECK_MS = 250L
    }
}
