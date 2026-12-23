package app.isle.overlay.scene

import androidx.compose.runtime.staticCompositionLocalOf

/**
 * Where the parts of a card's first row go, in pixels from the top of the card.
 *
 * Artwork, text and buttons share one centre line. The text decides where that is, because it is the only
 * part that has to stay clear of a camera in the middle.
 */
data class HeaderPlacement(val hero: Float, val text: Float, val trailing: Float, val height: Float) {
    companion object {
        /**
         * @param hero height of the artwork
         * @param text height of all lines together
         * @param trailing height of what is on the right, or 0
         */
        fun of(insets: CardInsets, hero: Float, text: Float, trailing: Float): HeaderPlacement {
            val line = maxOf(insets.center + text / 2f, insets.start + hero / 2f)
            val heroTop = line - hero / 2f
            val textTop = line - text / 2f
            // Buttons taller than everything else must not leave the card at the top.
            val trailingTop = maxOf(line - trailing / 2f, insets.end)
            return HeaderPlacement(heroTop, textTop, trailingTop, maxOf(line + hero / 2f, line + text / 2f, trailingTop + trailing))
        }
    }
}

/** The header of a card reports here where its artwork belongs, which is drawn outside of the card. */
internal val LocalHeroTop = staticCompositionLocalOf<(Float) -> Unit> { {} }
