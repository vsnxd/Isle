package app.isle.overlay.scene

import androidx.compose.runtime.Immutable
import androidx.compose.ui.geometry.Rect

/**
 * What the scene needs from whatever it is drawn in: the overlay window, or the preview in settings.
 *
 * The contract mirrors the one rule that keeps the overlay smooth: the window is resized once before
 * motion starts and once after it ends, never in between.
 */
interface SceneHost {

    /**
     * Makes room for [bounds] and returns once that much space is available for drawing.
     * Touches are routed by [SceneBounds.touch] from this moment on.
     */
    suspend fun reserve(bounds: SceneBounds)

    /** Motion has ended. The host may shrink to [bounds]. */
    fun settle(bounds: SceneBounds)

    /** For previews, which always have enough room. */
    object Unbounded : SceneHost {
        override suspend fun reserve(bounds: SceneBounds) = Unit
        override fun settle(bounds: SceneBounds) = Unit
    }
}

@Immutable
data class SceneBounds(
    /** Everything that may be drawn. Empty when the island is off screen. */
    val drawn: Rect,
    /** The only places that should react to touch. */
    val touch: List<Rect>,
)

enum class HitTarget { MAIN, BUBBLE }
