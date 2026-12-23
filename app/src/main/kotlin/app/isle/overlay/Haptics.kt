package app.isle.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.VibrationEffect.Composition
import android.os.Vibrator
import android.os.VibratorManager
import app.isle.core.Cue

/**
 * A distinct feel for every kind of movement.
 *
 * Built from the primitives of the device's own actuator where it has them, with predefined effects
 * as the fallback.
 */
class Haptics(context: Context) {

    private val vibrator: Vibrator =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            context.getSystemService(VibratorManager::class.java).defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Vibrator::class.java)
        }

    var enabled: Boolean = true

    private class Beat(val primitive: Int, val scale: Float, val delayMs: Int = 0)

    private val expand = effect(
        VibrationEffect.EFFECT_CLICK,
        Beat(Composition.PRIMITIVE_QUICK_RISE, 0.35f),
        Beat(Composition.PRIMITIVE_CLICK, 0.75f, delayMs = 30),
    )
    private val collapse = effect(
        VibrationEffect.EFFECT_TICK,
        Beat(Composition.PRIMITIVE_CLICK, 0.45f),
        Beat(Composition.PRIMITIVE_TICK, 0.3f, delayMs = 40),
    )
    private val dismiss = effect(
        VibrationEffect.EFFECT_CLICK,
        Beat(Composition.PRIMITIVE_QUICK_FALL, 0.65f),
    )
    private val limit = effect(
        VibrationEffect.EFFECT_DOUBLE_CLICK,
        Beat(Composition.PRIMITIVE_CLICK, 0.5f),
        Beat(Composition.PRIMITIVE_CLICK, 0.35f, delayMs = 70),
    )
    private val step = effect(VibrationEffect.EFFECT_TICK, Beat(Composition.PRIMITIVE_TICK, 0.7f))
    private val light = effect(VibrationEffect.EFFECT_TICK, Beat(Composition.PRIMITIVE_CLICK, 0.35f))

    fun play(cue: Cue) = when (cue) {
        Cue.EXPAND -> vibrate(expand)
        Cue.COLLAPSE -> vibrate(collapse)
        Cue.DISMISS -> vibrate(dismiss)
        Cue.LIMIT -> vibrate(limit)
        Cue.SWITCH -> vibrate(step)
        // The notification behind an alert already has its own sound or vibration.
        Cue.PEEK -> Unit
    }

    /** Something light: a digit under the finger, a threshold crossed. */
    fun tick() = vibrate(step)

    /** The confirmation that a tap was understood. */
    fun confirm() = vibrate(light)

    private fun vibrate(effect: VibrationEffect) {
        if (!enabled || !vibrator.hasVibrator()) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            // Follows the system's touch feedback setting, including its strength.
            vibrator.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_TOUCH))
        } else {
            vibrator.vibrate(effect)
        }
    }

    /** Lint cannot see that every [Beat] is made from one of the composition's own constants. */
    @SuppressLint("WrongConstant")
    private fun effect(fallback: Int, vararg beats: Beat): VibrationEffect {
        val primitives = beats.map { it.primitive }.toIntArray()
        if (!vibrator.areAllPrimitivesSupported(*primitives)) return VibrationEffect.createPredefined(fallback)
        return VibrationEffect.startComposition()
            .apply { beats.forEach { addPrimitive(it.primitive, it.scale, it.delayMs) } }
            .compose()
    }
}
