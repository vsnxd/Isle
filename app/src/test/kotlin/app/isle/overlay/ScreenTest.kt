package app.isle.overlay

import app.isle.core.Blocker
import app.isle.settings.AppRule
import app.isle.settings.IsleSettings
import app.isle.settings.Scroll
import app.isle.settings.Visibility
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ScreenTest {

    private val settings = IsleSettings()
    private val app = Screen(foreground = "com.example.reader")

    @Test
    fun `an ordinary app is no reason to hide`() {
        assertEquals(emptySet(), blockersFor(app, settings))
    }

    @Test
    fun `each reason hides the island, and each can be switched off`() {
        val none = Visibility(hideInFullscreen = false, hideInGames = false, hideOnLockScreen = false, hideInLandscape = false)
        val cases = listOf(
            Triple(app.copy(statusBarVisible = false), Blocker.FULLSCREEN, none.copy(hideInFullscreen = true)),
            Triple(app.copy(foregroundIsGame = true), Blocker.GAME, none.copy(hideInGames = true)),
            Triple(app.copy(isLocked = true), Blocker.LOCK_SCREEN, none.copy(hideOnLockScreen = true)),
            Triple(app.copy(sideways = true), Blocker.LANDSCAPE, none.copy(hideInLandscape = true)),
        )
        for ((screen, blocker, rule) in cases) {
            assertEquals(setOf(blocker), blockersFor(screen, settings.copy(visibility = rule)))
            assertEquals(emptySet(), blockersFor(screen, settings.copy(visibility = none)), "$blocker")
        }
    }

    @Test
    fun `turned off and screen off always count`() {
        assertEquals(setOf(Blocker.TURNED_OFF), blockersFor(app, settings.copy(enabled = false)))
        assertEquals(setOf(Blocker.SCREEN_OFF), blockersFor(app.copy(isOn = false), settings))
    }

    @Test
    fun `an app rule hides it only in that app`() {
        val rules = settings.withRule("com.example.reader", AppRule(hideIsland = true))
        assertEquals(setOf(Blocker.APP_RULE), blockersFor(app, rules))
        assertEquals(emptySet(), blockersFor(app.copy(foreground = "com.example.other"), rules))
    }

    @Test
    fun `the app behind the lock screen does not matter`() {
        val shown = settings.copy(visibility = Visibility(hideOnLockScreen = false))
        val locked = app.copy(isLocked = true, statusBarVisible = false, foregroundIsGame = true)
        assertEquals(emptySet(), blockersFor(locked, shown))
    }

    @Test
    fun `the tap strip leaves the status bar to a screen reader`() {
        assertFalse(stripActive(app.copy(exploredByTouch = true), settings))
        assertEquals(emptySet(), blockersFor(app.copy(exploredByTouch = true), settings))
    }

    @Test
    fun `the tap strip is there for apps with a status bar`() {
        assertTrue(stripActive(app, settings))
        assertFalse(stripActive(app.copy(statusBarVisible = false), settings))
        assertFalse(stripActive(app.copy(foregroundIsHome = true), settings))
        assertFalse(stripActive(app.copy(shadeOpen = true), settings))
        assertFalse(stripActive(app.copy(isLocked = true), settings))
        assertFalse(stripActive(app.copy(isOn = false), settings))
    }

    @Test
    fun `the tap strip can be switched off for good or for one app`() {
        assertFalse(stripActive(app, settings.copy(scroll = Scroll(enabled = false))))
        assertFalse(stripActive(app, settings.copy(enabled = false)))
        val rules = settings.withRule("com.example.reader", AppRule(noScroll = true))
        assertFalse(stripActive(app, rules))
        assertTrue(stripActive(app.copy(foreground = "com.example.other"), rules))
    }
}
