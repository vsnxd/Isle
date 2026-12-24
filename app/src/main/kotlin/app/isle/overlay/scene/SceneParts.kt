package app.isle.overlay.scene

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.AnimationVector2D
import androidx.compose.animation.core.AnimationVector3D
import androidx.compose.animation.core.TwoWayConverter
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import app.isle.core.LiveActivity

/** Width, height and corner in one value, so a single spring moves them together. */
@Immutable
data class BodySize(val width: Float, val height: Float, val corner: Float) {
    companion object {
        val Zero = BodySize(0f, 0f, 0f)
        val Threshold = BodySize(0.4f, 0.4f, 0.4f)
        val Converter = TwoWayConverter<BodySize, AnimationVector3D>(
            convertToVector = { AnimationVector3D(it.width, it.height, it.corner) },
            convertFromVector = { BodySize(it.v1, it.v2, it.v3) },
        )
    }
}

/** The second activity's bubble, relative to the end of the pill it belongs to. */
@Immutable
data class BubbleShape(
    /** Distance between pill and bubble. Negative while the bubble is still inside the pill. */
    val gap: Float,
    val diameter: Float,
) {
    companion object {
        val Threshold = BubbleShape(0.3f, 0.3f)
        val Converter = TwoWayConverter<BubbleShape, AnimationVector2D>(
            convertToVector = { AnimationVector2D(it.gap, it.diameter) },
            convertFromVector = { BubbleShape(it.v1, it.v2) },
        )
    }
}

/** Centre and size of an icon, relative to the top left corner of the shape that carries it. */
@Immutable
data class HeroBox(val x: Float, val y: Float, val size: Float) {
    companion object {
        val Threshold = HeroBox(0.4f, 0.4f, 0.4f)
        val Converter = TwoWayConverter<HeroBox, AnimationVector3D>(
            convertToVector = { AnimationVector3D(it.x, it.y, it.size) },
            convertFromVector = { HeroBox(it.v1, it.v2, it.v3) },
        )
    }
}

/** Identifies a piece of content, so that content which survives a state change is not rebuilt. */
sealed interface SlotKey {
    /** Beside the camera. [wide] adds a label for system alerts. */
    data class Sides(val id: String, val wide: Boolean = false) : SlotKey

    /** Below the camera. [banner] is the short version used while peeking. */
    data class ActivityCard(val id: String, val banner: Boolean = false) : SlotKey

    data object QuickActions : SlotKey
}

/** One piece of content on its way in, in place, or on its way out. */
@Stable
class Slot(val key: SlotKey, activity: LiveActivity?) {
    /** Frozen at its last value once the slot is on its way out. */
    var activity by mutableStateOf(activity)

    /** True while this is the content the island is showing or turning into. */
    var active by mutableStateOf(false)

    /** True while a finger decides how visible the content is. */
    var scrubbed by mutableStateOf(false)

    /** Side the content slides in from: -1 left, 1 right, 0 in place. */
    var enterFrom by mutableFloatStateOf(0f)

    /** 0 is gone, 1 is fully there. Drives opacity, scale and blur. */
    val reveal: Animatable<Float, AnimationVector1D> = Animatable(0f)

    var leadWidth by mutableFloatStateOf(Float.NaN)
    var trailWidth by mutableFloatStateOf(Float.NaN)
    var cardHeight by mutableFloatStateOf(Float.NaN)

    /** Where the card wants its artwork, from its top edge. Depends on how much text is beside it. */
    var heroTop by mutableFloatStateOf(Float.NaN)

    /** Null until the content has been measured, so the island never moves to a guess. */
    fun frameIn(layout: IslandLayout, cardTop: Float): Frame? = when (key) {
        is SlotKey.Sides ->
            if (leadWidth.isNaN() || trailWidth.isNaN()) null
            else layout.sides(leadWidth, trailWidth)
        is SlotKey.ActivityCard, SlotKey.QuickActions ->
            if (cardHeight.isNaN()) null else layout.card(cardHeight, cardTop)
    }
}

/**
 * The artwork or icon of an activity.
 *
 * It lives outside the slots because it survives them: the same picture grows from the pill into the
 * card, or hops into the bubble, instead of fading out in one place and in at another.
 */
@Stable
class Hero(val id: String, activity: LiveActivity, internal var carrier: Carrier) {
    enum class Carrier { BODY, BUBBLE }

    var activity by mutableStateOf(activity)
    var active by mutableStateOf(true)
    val box = Animatable(HeroBox(0f, 0f, 0f), HeroBox.Converter, HeroBox.Threshold)
    val reveal: Animatable<Float, AnimationVector1D> = Animatable(0f)
    internal var placed = false

    /** A drag has hidden it, because it has no place where the island is heading. */
    internal var dimmed = false
}

internal fun Frame.bodySize() = BodySize(width, height, corner)

internal fun Frame.place() = Offset(centerX, top)
