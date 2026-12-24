package app.isle.overlay

import app.isle.core.Blocker
import app.isle.core.IslandEvent
import app.isle.overlay.scene.IslandLayout
import app.isle.settings.Activities
import app.isle.settings.IsleSettings

/** What is going on around the island. */
data class Screen(
    val isOn: Boolean = true,
    val isLocked: Boolean = false,
    /** False in fullscreen video, photo viewers and most games. */
    val statusBarVisible: Boolean = true,
    val shadeOpen: Boolean = false,
    /** Package of the app the person is looking at. */
    val foreground: String? = null,
    val foregroundIsGame: Boolean = false,
    val foregroundIsHome: Boolean = false,
    /** Phone in landscape, with the camera at the side. */
    val sideways: Boolean = false,
    /** TalkBack or a similar screen reader is on. */
    val exploredByTouch: Boolean = false,
)

/** Every reason to keep the island off the screen. It shows only when there is none. */
fun blockersFor(screen: Screen, settings: IsleSettings): Set<Blocker> = buildSet {
    val rules = settings.visibility
    if (!settings.enabled) add(Blocker.TURNED_OFF)
    if (!screen.isOn) add(Blocker.SCREEN_OFF)
    if (screen.isLocked && rules.hideOnLockScreen) add(Blocker.LOCK_SCREEN)
    if (screen.sideways && rules.hideInLandscape) add(Blocker.LANDSCAPE)
    // Behind the lock screen the last app is still "in front", but nobody sees it.
    if (!screen.isLocked) {
        if (!screen.statusBarVisible && rules.hideInFullscreen) add(Blocker.FULLSCREEN)
        if (screen.foregroundIsGame && rules.hideInGames) add(Blocker.GAME)
        if (settings.ruleFor(screen.foreground).hideIsland) add(Blocker.APP_RULE)
    }
}

/**
 * Whether the transparent strip across the status bar takes touches.
 *
 * It is off wherever it would only get in the way: over an open shade, over fullscreen content, on
 * the lock screen, and on the home screen, where there is nothing to scroll and the shade should
 * follow the finger as usual. With TalkBack on, it would hide the clock and the battery from the
 * finger exploring them, so there the island's own "scroll to top" action takes over.
 */
fun stripActive(screen: Screen, settings: IsleSettings): Boolean =
    settings.enabled &&
        settings.scroll.enabled &&
        screen.isOn &&
        !screen.isLocked &&
        !screen.shadeOpen &&
        !screen.exploredByTouch &&
        screen.statusBarVisible &&
        !screen.foregroundIsHome &&
        !settings.ruleFor(screen.foreground).noScroll

/**
 * The person's order of importance. Beside a wide notch there is no room for a bubble, so there they are
 * stacked. Who only wants to see the first activity gets its card alone.
 */
fun Activities.configurationFor(layout: IslandLayout) =
    (split && !stacked && layout.hasRoomForBubble).let { bubble ->
        IslandEvent.Configured(order, allowSplit = bubble, stacks = split && !bubble, cards = if (split) layout.cardsThatFit else 0)
    }
