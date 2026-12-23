package app.isle.overlay

import kotlin.math.roundToInt

/**
 * How large one dp of the island is, in pixels.
 *
 * With plain dp the island covers a different share of every display: a lot on a narrow phone, next to
 * nothing on a tablet, and it stays put when only the resolution changes. Its own unit follows the width
 * of the display in pixels instead. What the person chose under "Display size" still applies on top.
 */
data class IslandScale(
    val unit: Float,
    /** The smallest area a finger can hit reliably. Never shrinks along with the island. */
    val minTouch: Float,
) {
    companion object {
        /** Width of the phones the proportions were drawn for. */
        private const val REFERENCE_WIDTH = 1080f / 2.625f

        /** Any smaller is hard to read. Any larger would hang out of a tablet's status bar. */
        private val Factors = 0.85f..1.3f
        private const val MIN_TOUCH = 48f

        /** For previews and tests: exactly the display's own dp. */
        fun plain(density: Float) = IslandScale(density, MIN_TOUCH * density)

        /**
         * @param width shorter side of the display in pixels, at the resolution in use
         * @param panelWidth the same at the highest resolution the panel has
         * @param panelDensity density the maker chose for that resolution
         */
        fun of(width: Int, density: Float, panelWidth: Int, panelDensity: Float): IslandScale {
            if (width <= 0 || panelWidth <= 0 || panelDensity <= 0f) return plain(density)
            // Another resolution normally brings its own density. If it did not, everything would keep
            // its size in pixels, so the share of the display has to be worked out here.
            val onlyPixelsChanged = width != panelWidth && density == panelDensity
            val real = if (onlyPixelsChanged) density * width / panelWidth else density
            val factor = (panelWidth / panelDensity / REFERENCE_WIDTH).coerceIn(Factors)
            // Whole percents, so that a phone as wide as the reference gets exactly its own dp.
            val unit = real * (factor * 100).roundToInt() / 100f
            return IslandScale(unit, MIN_TOUCH * maxOf(real, unit))
        }
    }
}
