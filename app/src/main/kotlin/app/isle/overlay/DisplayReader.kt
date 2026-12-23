package app.isle.overlay

import android.content.Context
import android.graphics.Region
import android.os.Build
import android.util.DisplayMetrics
import android.view.Display
import android.view.DisplayCutout
import android.view.WindowInsets
import android.view.WindowManager
import androidx.compose.ui.geometry.Rect

/** Reads [DisplayFacts] for [display]. [context] must be a window context, or the numbers lag behind. */
internal fun readDisplayFacts(context: Context, display: Display): DisplayFacts {
    val metrics = context.getSystemService(WindowManager::class.java).maximumWindowMetrics
    val bounds = metrics.bounds
    val density = context.resources.displayMetrics.density
    return DisplayFacts(
        width = bounds.width(),
        height = bounds.height(),
        density = density,
        // Some devices have a status bar that is shorter than the cutout next to it.
        statusBarHeight = metrics.windowInsets
            .getInsetsIgnoringVisibility(WindowInsets.Type.statusBars() or WindowInsets.Type.displayCutout()).top,
        topCutout = display.cutout?.topBounds(),
        scale = IslandScale.of(
            width = minOf(bounds.width(), bounds.height()),
            density = density,
            panelWidth = display.supportedModes.maxOfOrNull { minOf(it.physicalWidth, it.physicalHeight) } ?: 0,
            panelDensity = DisplayMetrics.DENSITY_DEVICE_STABLE / DisplayMetrics.DENSITY_DEFAULT.toFloat(),
        ),
    )
}

/**
 * Bounds of the cutout at the top edge.
 *
 * The rectangle Android reports always starts at the screen edge, even for a hole well below it.
 * From Android 12 on the actual outline is available and gives the hole itself.
 */
private fun DisplayCutout.topBounds(): Rect? {
    val reported = boundingRectTop
    if (reported.isEmpty) return null
    val path = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) cutoutPath else null
    if (path != null) {
        val hole = Region().apply { setPath(path, Region(reported)) }.bounds
        if (!hole.isEmpty) return Rect(hole.left.toFloat(), hole.top.toFloat(), hole.right.toFloat(), hole.bottom.toFloat())
    }
    return Rect(reported.left.toFloat(), reported.top.toFloat(), reported.right.toFloat(), reported.bottom.toFloat())
}
