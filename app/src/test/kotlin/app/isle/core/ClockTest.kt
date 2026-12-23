package app.isle.core

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class ClockTest {

    @Test
    fun `a countdown shows one second until the very end and never goes below zero`() {
        val clock = LiveClock(anchorElapsed = 10_000, countsDown = true)
        assertEquals(10, clock.secondsAt(0))
        assertEquals(1, clock.secondsAt(9_001))
        assertEquals(1, clock.secondsAt(9_999))
        assertEquals(0, clock.secondsAt(10_000))
        assertEquals(0, clock.secondsAt(15_000))
    }

    @Test
    fun `a stopwatch rounds down`() {
        val clock = LiveClock(anchorElapsed = 1_000, countsDown = false)
        assertEquals(0, clock.secondsAt(1_999))
        assertEquals(1, clock.secondsAt(2_000))
        assertEquals(0, clock.secondsAt(0))
    }

    @Test
    fun `waking up for the next tick changes the number exactly once`() {
        for (countsDown in listOf(true, false)) {
            val clock = LiveClock(anchorElapsed = if (countsDown) 60_500 else 250, countsDown = countsDown)
            var now = 1_234L
            repeat(20) {
                val shown = clock.secondsAt(now)
                val next = now + clock.millisToNextTick(now)
                assertEquals(shown, clock.secondsAt(next - 1))
                assertEquals(shown + if (countsDown) -1 else 1, clock.secondsAt(next))
                now = next
            }
        }
    }

    @Test
    fun `a paused clock stands still`() {
        val clock = LiveClock(anchorElapsed = 0, countsDown = true, frozenMs = 42_000)
        assertFalse(clock.isRunning)
        assertEquals(42_000, clock.valueAt(999_999))
    }

    @Test
    fun `the playhead moves with the speed and stays inside the track`() {
        val head = Playhead(positionMs = 10_000, durationMs = 60_000, updatedAtElapsed = 1_000, speed = 1.5f)
        assertEquals(13_000, head.positionAt(3_000))
        assertEquals(60_000, head.positionAt(900_000))
        assertEquals(1f, head.fractionAt(900_000))
        assertEquals(10_000, head.copy(speed = 0f).positionAt(900_000))
        assertEquals(0f, Playhead().fractionAt(5_000), "a live stream has no length")
    }

    @Test
    fun `clock text`() {
        assertEquals("0:00", formatClock(-5))
        assertEquals("0:07", formatClock(7))
        assertEquals("4:05", formatClock(245))
        assertEquals("59:59", formatClock(3_599))
        assertEquals("1:04:05", formatClock(3_845))
    }
}
