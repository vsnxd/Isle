package app.isle.design

import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.spring
import androidx.compose.material3.MotionScheme
import androidx.compose.runtime.Immutable
import kotlinx.serialization.Serializable

@Serializable
enum class MotionPreset { CALM, EXPRESSIVE, EXTRA_BOUNCY }

fun MotionPreset.scheme(): MotionScheme = when (this) {
    MotionPreset.CALM -> MotionScheme.standard()
    MotionPreset.EXPRESSIVE -> MotionScheme.expressive()
    MotionPreset.EXTRA_BOUNCY -> BouncyMotionScheme
}

/** Material's expressive scheme with the damping turned down for people who want more swing. */
private object BouncyMotionScheme : MotionScheme {
    private val defaultSpatial = spring<Any>(dampingRatio = 0.58f, stiffness = 340f)
    private val fastSpatial = spring<Any>(dampingRatio = 0.48f, stiffness = 720f)
    private val slowSpatial = spring<Any>(dampingRatio = 0.62f, stiffness = 190f)
    private val defaultEffects = spring<Any>(dampingRatio = 1f, stiffness = 1_600f)
    private val fastEffects = spring<Any>(dampingRatio = 1f, stiffness = 3_800f)
    private val slowEffects = spring<Any>(dampingRatio = 1f, stiffness = 800f)

    @Suppress("UNCHECKED_CAST")
    private fun <T> SpringSpec<Any>.typed(): FiniteAnimationSpec<T> = this as FiniteAnimationSpec<T>

    override fun <T> defaultSpatialSpec(): FiniteAnimationSpec<T> = defaultSpatial.typed()
    override fun <T> fastSpatialSpec(): FiniteAnimationSpec<T> = fastSpatial.typed()
    override fun <T> slowSpatialSpec(): FiniteAnimationSpec<T> = slowSpatial.typed()
    override fun <T> defaultEffectsSpec(): FiniteAnimationSpec<T> = defaultEffects.typed()
    override fun <T> fastEffectsSpec(): FiniteAnimationSpec<T> = fastEffects.typed()
    override fun <T> slowEffectsSpec(): FiniteAnimationSpec<T> = slowEffects.typed()
}

/**
 * The springs the island moves with, taken from a Material [MotionScheme].
 *
 * Each accessor takes a visibility threshold. The scheme's own springs stop at 0.01 px, which keeps
 * frames coming for a third of a second after the eye sees nothing move, so the island uses the same
 * damping and stiffness but stops as soon as the remainder is invisible.
 */
@Immutable
class IslandSprings(val scheme: MotionScheme, val reduced: Boolean = false) {

    private val morph = scheme.defaultSpatialSpec<Float>().toCurve().steady()
    private val quick = scheme.fastSpatialSpec<Float>().toCurve().steady()
    private val effects = scheme.defaultEffectsSpec<Float>().toCurve()
    private val quickEffects = scheme.fastEffectsSpec<Float>().toCurve()

    /** Width, height, corners and position of the island. */
    fun <T> morph(threshold: T? = null): SpringSpec<T> = morph.spec(threshold)

    /** Small, quick movements: press, release, the bubble. */
    fun <T> quick(threshold: T? = null): SpringSpec<T> = quick.spec(threshold)

    /** Opacity, blur and colour. Never overshoots. */
    fun fade(): SpringSpec<Float> = effects.spec(FADE_THRESHOLD)

    /** Content on its way out. */
    fun fadeOut(): SpringSpec<Float> = quickEffects.spec(FADE_THRESHOLD)

    private class Curve(val damping: Float, val stiffness: Float) {
        fun <T> spec(threshold: T?): SpringSpec<T> = spring(damping, stiffness, threshold)
    }

    /** Reduced motion still answers to the finger, but nothing swings past its goal. */
    private fun Curve.steady() = if (reduced) Curve(Spring.DampingRatioNoBouncy, stiffness) else this

    private fun FiniteAnimationSpec<Float>.toCurve(): Curve =
        if (this is SpringSpec<Float>) Curve(dampingRatio, stiffness)
        else Curve(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium)

    private companion object {
        const val FADE_THRESHOLD = 0.004f
    }
}
