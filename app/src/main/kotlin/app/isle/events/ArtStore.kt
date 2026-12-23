package app.isle.events

import android.graphics.Bitmap
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.scale
import androidx.palette.graphics.Palette
import app.isle.overlay.content.Art
import app.isle.overlay.content.ArtSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Pictures for the island, kept in memory only and only for as long as their activity lives.
 * Belongs to the main thread, except for [prepare].
 */
@Stable
class ArtStore : ArtSource {

    private val pictures = mutableStateMapOf<String, Art>()

    override fun get(key: String?): Art? = key?.let { pictures[it] }

    fun put(key: String, art: Art) {
        pictures[key] = art
    }

    fun remove(key: String?) {
        if (key != null) pictures.remove(key)
    }

    companion object {
        /** Largest size a hero is ever drawn at, on the densest displays. */
        private const val MAX_SIDE = 256
        private const val MIN_CONTRAST = 5.5

        /** Shrinks [bitmap], makes it safe to keep and picks its accent. Runs in the background. */
        suspend fun prepare(bitmap: Bitmap, style: Art.Style): Art = withContext(Dispatchers.Default) {
            val longest = maxOf(bitmap.width, bitmap.height)
            val small = if (longest > MAX_SIDE) {
                val factor = MAX_SIDE.toFloat() / longest
                bitmap.softwareCopy().scale(
                    (bitmap.width * factor).toInt().coerceAtLeast(1),
                    (bitmap.height * factor).toInt().coerceAtLeast(1),
                )
            } else {
                bitmap.softwareCopy()
            }
            Art(small.asImageBitmap(), accentOf(small), style)
        }

        /** The player may recycle its bitmap at any time, and palettes cannot read hardware ones. */
        private fun Bitmap.softwareCopy(): Bitmap = copy(Bitmap.Config.ARGB_8888, false) ?: this

        /** The most lively colour of the picture, lightened until it reads well on black. */
        fun accentOf(bitmap: Bitmap): Int? {
            // By default the palette leaves out skin tones, and every orange or brown cover with them.
            val palette = Palette.from(bitmap).clearFilters().maximumColorCount(16).generate()
            val swatch = palette.vibrantSwatch ?: palette.lightVibrantSwatch ?: palette.darkVibrantSwatch
                ?: palette.lightMutedSwatch ?: palette.mutedSwatch ?: palette.dominantSwatch ?: return null
            return readableOnBlack(swatch.rgb)
        }

        fun readableOnBlack(color: Int): Int {
            val hsl = FloatArray(3)
            ColorUtils.colorToHSL(color, hsl)
            var result = ColorUtils.HSLToColor(hsl)
            while (ColorUtils.calculateContrast(result, 0xFF000000.toInt()) < MIN_CONTRAST && hsl[2] < 0.98f) {
                hsl[2] = (hsl[2] + 0.03f).coerceAtMost(1f)
                result = ColorUtils.HSLToColor(hsl)
            }
            return result
        }
    }
}
