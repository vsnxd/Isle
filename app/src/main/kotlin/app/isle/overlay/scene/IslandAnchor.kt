package app.isle.overlay.scene

import androidx.compose.runtime.Immutable

/** Where the camera sits inside the island, which decides where content may go. */
enum class CameraSide {
    /** Content on both sides of the camera. */
    CENTER,

    /** Camera in the top left corner: everything to its right. */
    START,

    /** Camera in the top right corner: everything to its left. */
    END,

    /** No camera at the top of the display: use the whole island. */
    NONE,
}

/** The camera hole, in [Frame] coordinates. */
@Immutable
data class Camera(
    val side: CameraSide,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
) {
    val centerY: Float get() = (top + bottom) / 2f
}

/** Everything the scene needs to know about the display it is drawn on. */
@Immutable
data class IslandAnchor(
    /** Centre of the empty island in screen pixels. Zero for every [Frame] x coordinate. */
    val centerX: Float,
    val idle: Frame,
    val camera: Camera,
    val screenWidth: Float,
    val screenHeight: Float,
    val statusBarHeight: Float,
    /** False where an empty pill would only be clutter, for example beside the camera in landscape. */
    val showIdle: Boolean = true,
    /** Thickness of the outline around the camera, which lies on the inner edge of [idle]. 0 without one. */
    val ring: Float = 0f,
) {
    /** Screen edges in [Frame] coordinates. */
    val screenLeft: Float get() = -centerX
    val screenRight: Float get() = screenWidth - centerX
}
