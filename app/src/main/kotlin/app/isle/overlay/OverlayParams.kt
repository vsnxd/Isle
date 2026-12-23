package app.isle.overlay

import android.graphics.PixelFormat
import android.view.Gravity
import android.view.WindowManager.LayoutParams

/**
 * Shared by the island and the tap strip.
 *
 * TYPE_ACCESSIBILITY_OVERLAY is the only window type open to apps that sits above the status bar and
 * receives touches there. The gravity keeps x relative to the middle of the screen, so a window that
 * changes its width around its own centre never needs a new x.
 */
internal fun overlayParams(title: String): LayoutParams = LayoutParams(
    LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
    LayoutParams.FLAG_LAYOUT_IN_SCREEN or
        LayoutParams.FLAG_LAYOUT_NO_LIMITS or
        LayoutParams.FLAG_NOT_FOCUSABLE or
        LayoutParams.FLAG_NOT_TOUCH_MODAL or
        LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
        LayoutParams.FLAG_HARDWARE_ACCELERATED,
    PixelFormat.TRANSLUCENT,
).apply {
    gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
    layoutInDisplayCutoutMode = LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
    fitInsetsTypes = 0
    softInputMode = LayoutParams.SOFT_INPUT_ADJUST_NOTHING
    windowAnimations = 0
    this.title = title
}
