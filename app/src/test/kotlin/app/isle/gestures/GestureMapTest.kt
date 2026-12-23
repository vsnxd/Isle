package app.isle.gestures

import app.isle.core.ActivityContent
import app.isle.core.LiveClock
import app.isle.core.Playhead
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class GestureMapTest {

    private val media = ActivityContent.Media("title", "artist", isPlaying = true, playhead = Playhead())
    private val timer = ActivityContent.Timer("Pasta", LiveClock(0, countsDown = true))

    @Test
    fun `defaults of the empty island`() {
        val map = GestureMap()
        fun idle(gesture: Gesture) = map.actionFor(gesture, isActive = false)
        assertEquals(IslandAction.SCROLL_TO_TOP, idle(Gesture.TAP))
        assertEquals(IslandAction.QUICK_ACTIONS, idle(Gesture.LONG_PRESS))
        assertEquals(IslandAction.BRING_BACK, idle(Gesture.SWIPE_LEFT))
        assertEquals(IslandAction.BRING_BACK, idle(Gesture.SWIPE_RIGHT))
        assertEquals(IslandAction.NONE, idle(Gesture.SWIPE_UP))
        assertEquals(IslandAction.NOTIFICATION_SHADE, idle(Gesture.SWIPE_DOWN))
        assertEquals(IslandAction.NONE, idle(Gesture.DOUBLE_TAP), "otherwise every tap would have to wait")
    }

    @Test
    fun `defaults of the busy island`() {
        val map = GestureMap()
        fun active(gesture: Gesture) = map.actionFor(gesture, isActive = true)
        assertEquals(IslandAction.SCROLL_TO_TOP, active(Gesture.TAP), "the same as when nothing is showing")
        assertEquals(IslandAction.EXPAND, active(Gesture.LONG_PRESS))
        assertEquals(IslandAction.SWITCH_ACTIVITY, active(Gesture.SWIPE_LEFT))
        assertEquals(IslandAction.SWITCH_ACTIVITY, active(Gesture.SWIPE_RIGHT))
        assertEquals(IslandAction.COLLAPSE_OR_DISMISS, active(Gesture.SWIPE_UP))
        assertEquals(IslandAction.EXPAND, active(Gesture.SWIPE_DOWN))
        assertEquals(IslandAction.PLAY_PAUSE, active(Gesture.DOUBLE_TAP))
    }

    @Test
    fun `a tap depends on what it lands on`() {
        val map = GestureMap()
        assertEquals(IslandAction.EXPAND, map.actionOn(Gesture.TAP, media, isCard = false), "music shows its controls")
        assertEquals(IslandAction.NONE, map.actionOn(Gesture.TAP, media, isCard = true), "only the artwork opens the app")
        assertEquals(IslandAction.SCROLL_TO_TOP, map.actionOn(Gesture.TAP, timer, isCard = false))
        assertEquals(IslandAction.OPEN_APP, map.actionOn(Gesture.TAP, timer, isCard = true))
        for (gesture in Gesture.entries - Gesture.TAP) for (isCard in listOf(false, true)) {
            assertEquals(map.actionFor(gesture, isActive = true), map.actionOn(gesture, media, isCard))
        }
    }

    @Test
    fun `another choice for the tap wins on the pill`() {
        val light = GestureMap().with(Gesture.TAP, isActive = true, IslandAction.FLASHLIGHT)
        for (content in listOf(media, timer)) for (isCard in listOf(false, true)) {
            assertEquals(IslandAction.FLASHLIGHT, light.actionOn(Gesture.TAP, content, isCard))
        }
        val open = GestureMap().with(Gesture.TAP, isActive = true, IslandAction.OPEN_APP)
        assertEquals(IslandAction.OPEN_APP, open.actionOn(Gesture.TAP, media, isCard = false))
        assertEquals(IslandAction.NONE, open.actionOn(Gesture.TAP, media, isCard = true))
    }

    @Test
    fun `holding an activity can open the quick actions, but never in place of something to answer`() {
        val map = GestureMap().with(Gesture.LONG_PRESS, isActive = true, IslandAction.QUICK_ACTIONS)
        assertFalse(GestureMap().holdsForQuickActions)
        assertTrue(map.holdsForQuickActions)
        val message = ActivityContent.Message(sender = "Noor", text = "Seven?")
        fun call(phase: ActivityContent.Call.Phase) = ActivityContent.Call(caller = "Alex", phase = phase)
        for (isCard in listOf(false, true)) {
            fun hold(content: ActivityContent) = map.actionOn(Gesture.LONG_PRESS, content, isCard)
            assertEquals(IslandAction.QUICK_ACTIONS, hold(media))
            assertEquals(IslandAction.QUICK_ACTIONS, hold(timer))
            assertEquals(IslandAction.QUICK_ACTIONS, hold(call(ActivityContent.Call.Phase.ONGOING)))
            assertEquals(IslandAction.EXPAND, hold(call(ActivityContent.Call.Phase.RINGING)))
            assertEquals(IslandAction.EXPAND, hold(message))
        }
        assertEquals(IslandAction.EXPAND, map.actionOn(Gesture.SWIPE_DOWN, timer, isCard = false), "the card stays within reach")
    }

    @Test
    fun `remapping one gesture leaves the others and the other state alone`() {
        val map = GestureMap().with(Gesture.TAP, isActive = false, IslandAction.FLASHLIGHT)
        assertEquals(IslandAction.FLASHLIGHT, map.actionFor(Gesture.TAP, isActive = false))
        assertEquals(IslandAction.SCROLL_TO_TOP, map.actionFor(Gesture.TAP, isActive = true))
        assertEquals(IslandAction.QUICK_ACTIONS, map.actionFor(Gesture.LONG_PRESS, isActive = false))
    }

    @Test
    fun `gestures missing from old settings fall back to their default`() {
        val map = GestureMap(idle = emptyMap(), active = emptyMap())
        for (gesture in Gesture.entries) for (isActive in listOf(false, true)) {
            assertEquals(GestureMap().actionFor(gesture, isActive), map.actionFor(gesture, isActive))
        }
    }

    @Test
    fun `every action can be chosen somewhere, but the empty island offers none that need an activity`() {
        assertEquals(IslandAction.entries, GestureMap.choices(isActive = true))
        assertTrue(GestureMap.choices(isActive = false).none { it.needsActivity })
        assertTrue(IslandAction.SCROLL_TO_TOP in GestureMap.choices(isActive = false))
    }

    @Test
    fun `play and pause only make a tap wait on media`() {
        assertTrue(IslandAction.PLAY_PAUSE.appliesTo(media))
        assertFalse(IslandAction.PLAY_PAUSE.appliesTo(timer))
        assertFalse(IslandAction.NONE.appliesTo(media))
        assertTrue(IslandAction.FLASHLIGHT.appliesTo(timer))
    }
}
