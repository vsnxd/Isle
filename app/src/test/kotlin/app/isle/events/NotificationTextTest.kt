package app.isle.events

import app.isle.events.CallButtons.Role
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class NotificationTextTest {

    // region Navigation

    private fun read(title: String, text: String = "", subText: String = "", isNavigation: Boolean = true) =
        NavigationText.read(title, text, subText, isNavigation)

    @Test
    fun `distance and turn on separate lines, in either order`() {
        val expected = NavigationText.Reading("350 m", "Turn right onto Mill Road", "12:45")
        assertEquals(expected, read("350 m", "Turn right onto Mill Road", "12:45"))
        assertEquals(expected, read("Turn right onto Mill Road", "350 m", "12:45"))
    }

    @Test
    fun `distance and turn on one line`() {
        assertEquals("Turn left", read("0.3 mi – Turn left")?.instruction)
        assertEquals("Turn left · towards the station", read("500 ft · Turn left", "towards the station")?.instruction)
    }

    @Test
    fun `units from around the world`() {
        val samples = mapOf(
            "1,2 km" to "1,2 km", "200 metres" to "200 metres", "1/4 mi" to "1/4 mi", "½ mi" to "½ mi",
            "800 yd" to "800 yd", "2 км" to "2 км", "300米后右转" to "300米", "1.5キロ先" to "1.5キロ",
        )
        for ((line, distance) in samples) assertEquals(distance, read(line)?.distance, line)
    }

    @Test
    fun `minutes and names are not distances`() {
        assertNull(read("5 min", "until your ride arrives", isNavigation = false))
        assertNull(read("3 messages", isNavigation = false))
        assertEquals("", read("Head north", "Rerouting…")?.distance)
    }

    @Test
    fun `an arrival line needs a number`() {
        assertNull(read("350 m", "Turn right", "Driving")?.eta)
        assertNull(read("", ""))
    }

    // endregion

    // region Calls

    private val german = mapOf(Role.ANSWER to "Annehmen", Role.DECLINE to "Ablehnen", Role.HANG_UP to "Auflegen")

    private fun role(title: String, color: Int? = null, isRinging: Boolean = true) =
        CallButtons.roleOf(title, german, color, isRinging)

    @Test
    fun `buttons are recognised by the system's words and by English ones`() {
        assertEquals(Role.ANSWER, role("annehmen"))
        assertEquals(Role.HANG_UP, role("Auflegen", isRinging = false))
        assertEquals(Role.DECLINE, role("Decline"))
        assertEquals(Role.HANG_UP, role(" End call "))
    }

    @Test
    fun `and otherwise by their colour`() {
        val green = 0xFF188038.toInt()
        val red = 0xFFD93025.toInt()
        assertEquals(Role.ANSWER, role("Rangehen", green))
        assertEquals(Role.DECLINE, role("Wegdrücken", red))
        assertEquals(Role.HANG_UP, role("Schluss", red, isRinging = false))
        assertNull(role("Stumm", 0xFF444444.toInt()))
        assertNull(role("Stumm"))
        assertNull(role(""))
    }

    // endregion

    // region Clocks

    @Test
    fun `countdowns show the same number as Android does`() {
        // Android's chronometer rounds down: 9.5 seconds before the end it reads 0:09.
        val clock = Clocks.running(zeroElapsed = 100_000, countsDown = true)
        assertEquals(9, clock.secondsAt(90_500))
        assertEquals(10, clock.secondsAt(90_000))
        assertEquals(0, clock.secondsAt(99_500))
    }

    @Test
    fun `stopwatches count from their start`() {
        assertEquals(5, Clocks.running(zeroElapsed = 1_000, countsDown = false).secondsAt(6_400))
    }

    @Test
    fun `a paused clock keeps the value it had when the app wrote it down`() {
        assertEquals(30, Clocks.paused(zeroElapsed = 100_000, countsDown = true, readAtElapsed = 70_000).secondsAt(500_000))
        assertEquals(12, Clocks.paused(zeroElapsed = 10_000, countsDown = false, readAtElapsed = 22_300).secondsAt(500_000))
        assertEquals(0, Clocks.paused(zeroElapsed = 10_000, countsDown = true, readAtElapsed = 22_300).secondsAt(0))
    }

    // endregion
}
