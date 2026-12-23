package app.isle.gestures

import app.isle.gestures.GestureEngine.Timeout
import org.junit.Test
import kotlin.math.roundToInt
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class GestureEngineTest {

    private val log = ArrayList<String>()
    private var held = -1L
    private val running = HashSet<Timeout>()
    private var wantsDoubleTap = false
    private var acceptsDrag = true

    /** The clock the touches go by. */
    private var now = 1_000L

    private val engine = GestureEngine(
        config = GestureEngine.Config(touchSlop = 10f, doubleTapSlop = 40f, longPressMs = 400, doubleTapMs = 300),
        timers = object : GestureEngine.Timers {
            override fun start(timeout: Timeout, delayMs: Long) {
                running += timeout
            }

            override fun cancel(timeout: Timeout) {
                running -= timeout
            }
        },
        listener = object : GestureEngine.Listener {
            override fun wantsDoubleTap(x: Float, y: Float) = wantsDoubleTap
            override fun onPress(x: Float, y: Float) = note("press")
            override fun onRelease() = note("release")
            override fun onTap(x: Float, y: Float) = note("tap ${x.roundToInt()}")
            override fun onDoubleTap(x: Float, y: Float) = note("double")
            override fun onLongPress(x: Float, y: Float) = note("long")
            override fun onDragStart(direction: Direction, x: Float, y: Float): Boolean {
                note("start $direction")
                return acceptsDrag
            }
            override fun onDrag(dx: Float, dy: Float, heldMs: Long) {
                held = heldMs
                note("drag ${dx.roundToInt()},${dy.roundToInt()}")
            }
            override fun onDragEnd(dx: Float, dy: Float, velocityX: Float, velocityY: Float) =
                note("end ${dx.roundToInt()},${dy.roundToInt()} at ${velocityY.roundToInt()}")
            override fun onDragCancel(dx: Float, dy: Float, velocityX: Float, velocityY: Float) =
                note("cancel ${dx.roundToInt()},${dy.roundToInt()} at ${velocityY.roundToInt()}")
            override fun onFinish() = note("finish")
        },
    )

    private fun note(what: String) {
        log += what
    }

    private fun taken(): List<String> = log.toList().also { log.clear() }

    /** The overlay offers every touch to its buttons first and only then keeps it for itself. */
    private fun down(x: Float = 100f) {
        downOnButton(x)
        engine.down(x, 50f, now, ownsTaps = true)
    }

    private fun downOnButton(x: Float = 100f) = engine.down(x, 50f, now, ownsTaps = false)

    private fun move(x: Float, y: Float): Boolean {
        now += 10
        return engine.move(x, y, now)
    }

    private fun up(x: Float, y: Float, velocityY: Float = 0f) {
        now += 10
        engine.up(x, y, now, 0f, velocityY)
    }

    private fun tap(x: Float = 100f) {
        down(x)
        up(x, 50f)
        now += 100
    }

    private fun elapse(timeout: Timeout) {
        assertTrue(running.remove(timeout), "$timeout is not running")
        engine.onTimeout(timeout)
    }

    // region Taps

    @Test
    fun `without a double tap action a tap counts at once`() {
        tap()
        assertEquals(listOf("press", "release", "tap 100", "finish"), taken())
        assertTrue(running.isEmpty())
    }

    @Test
    fun `with a double tap action a tap waits for a second one`() {
        wantsDoubleTap = true
        tap()
        assertEquals(listOf("press", "release", "finish"), taken())
        elapse(Timeout.SINGLE_TAP)
        assertEquals(listOf("tap 100"), taken())
    }

    @Test
    fun `two quick taps are one double tap`() {
        wantsDoubleTap = true
        tap(100f)
        tap(110f)
        assertEquals(1, log.count { it == "double" })
        assertTrue(log.none { it.startsWith("tap") })
        assertTrue(running.isEmpty())
    }

    @Test
    fun `two taps in different places are two taps`() {
        wantsDoubleTap = true
        tap(100f)
        tap(300f)
        elapse(Timeout.SINGLE_TAP)
        assertEquals(listOf("tap 100", "tap 300"), taken().filter { it.startsWith("tap") })
    }

    @Test
    fun `two slow taps are two taps, even if they arrive together`() {
        wantsDoubleTap = true
        tap(100f)
        now += 400
        tap(110f)
        elapse(Timeout.SINGLE_TAP)
        assertEquals(listOf("tap 100", "tap 110"), taken().filter { it.startsWith("tap") || it == "double" })
    }

    @Test
    fun `a double tap that turns into a drag is a drag, and the first tap is not repeated`() {
        wantsDoubleTap = true
        tap()
        down()
        move(100f, 100f)
        up(100f, 100f, velocityY = 900f)
        assertTrue(log.none { it.startsWith("tap") || it == "double" })
        assertTrue("start DOWN" in log)
    }

    @Test
    fun `a tap still counts when the next one is on a button`() {
        wantsDoubleTap = true
        tap()
        downOnButton()
        engine.cancel()
        assertTrue(log.none { it.startsWith("tap") || it == "double" })
        elapse(Timeout.SINGLE_TAP)
        assertEquals("tap 100", taken().last())
    }

    @Test
    fun `a tap does not go off in the middle of a drag that began on a button`() {
        wantsDoubleTap = true
        tap()
        downOnButton()
        move(100f, 100f)
        assertTrue(engine.isDragging)
        assertFalse(Timeout.SINGLE_TAP in running)
        assertTrue(log.none { it.startsWith("tap") })
    }

    // endregion

    // region Long press

    @Test
    fun `a long press fires while the finger is down and swallows the tap`() {
        down()
        elapse(Timeout.LONG_PRESS)
        move(100f, 300f)
        up(100f, 300f)
        assertEquals(listOf("press", "release", "long", "finish"), taken())
    }

    @Test
    fun `moving first rules out the long press`() {
        down()
        move(130f, 50f)
        assertFalse(Timeout.LONG_PRESS in running)
        now += 600
        up(130f, 50f)
        assertFalse("long" in log)
    }

    @Test
    fun `a finger held long enough is a long press, even if its timer is late`() {
        down()
        now += 600
        up(100f, 50f)
        assertEquals(listOf("press", "release", "long", "finish"), taken())
        assertTrue(running.isEmpty())
    }

    @Test
    fun `a finger that only moves after a long press does not drag, even if the timer is late`() {
        down()
        now += 600
        assertFalse(move(100f, 100f))
        assertEquals(listOf("press", "release", "long"), taken())
        up(100f, 100f)
        assertEquals(listOf("finish"), taken())
    }

    @Test
    fun `holding a button is no long press`() {
        downOnButton()
        now += 600
        up(100f, 50f)
        assertEquals(listOf("finish"), taken())
    }

    // endregion

    // region Drags

    @Test
    fun `small movements are still a tap`() {
        down()
        assertFalse(move(106f, 55f))
        up(106f, 55f)
        assertTrue("tap 106" in log)
    }

    @Test
    fun `a drag starts at zero and then follows the finger exactly`() {
        down()
        assertTrue(move(100f, 61f))
        assertTrue(engine.isDragging)
        move(100f, 90f)
        up(100f, 95f, velocityY = 1_200f)
        assertEquals(
            listOf("press", "start DOWN", "release", "drag 0,1", "drag 0,30", "end 0,35 at 1200", "finish"),
            taken(),
        )
    }

    @Test
    fun `a drag knows how long the finger has been down`() {
        down()
        now += 200
        move(100f, 90f)
        assertEquals(210, held)
        now += 500
        move(100f, 120f)
        assertEquals(720, held)
        engine.cancel(100f, 130f, 0f, 0f)
        assertEquals(720, held)
    }

    @Test
    fun `the stronger direction decides`() {
        for ((to, direction) in listOf((130f to 60f) to "RIGHT", (70f to 40f) to "LEFT", (90f to 10f) to "UP", (110f to 90f) to "DOWN")) {
            down()
            move(to.first, to.second)
            up(to.first, to.second)
            assertTrue("start $direction" in taken(), direction)
        }
    }

    @Test
    fun `a refused drag stays refused until the finger is lifted`() {
        acceptsDrag = false
        down()
        assertFalse(move(100f, 100f))
        assertFalse(move(100f, 200f))
        up(100f, 200f)
        assertEquals(listOf("press", "start DOWN", "release", "finish"), taken())
    }

    @Test
    fun `on a button only drags matter`() {
        downOnButton()
        up(100f, 50f)
        assertEquals(listOf("finish"), taken())
        downOnButton()
        assertTrue(running.isEmpty())
        assertTrue(move(100f, 20f))
        assertEquals("start UP", taken().first())
    }

    // endregion

    // region Touches that are taken away

    @Test
    fun `a cancelled press is not a tap`() {
        down()
        engine.cancel()
        assertEquals(listOf("press", "release", "finish"), taken())
        assertTrue(running.isEmpty())
    }

    @Test
    fun `a drag that is taken away keeps its distance and speed`() {
        down()
        move(100f, 90f)
        engine.cancel(0f, 2_000f)
        assertTrue("cancel 0,30 at 2000" in taken())
    }

    @Test
    fun `a swipe can be over before its first movement arrives`() {
        down()
        engine.cancel(100f, 140f, 0f, 3_000f)
        assertEquals(
            listOf("press", "start DOWN", "release", "drag 0,80", "cancel 0,80 at 3000", "finish"),
            taken(),
        )
    }

    // endregion
}
