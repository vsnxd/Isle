package app.isle.events

import app.isle.events.MediaButtons.Role.NEXT
import app.isle.events.MediaButtons.Role.PLAY_PAUSE
import app.isle.events.MediaButtons.Role.PREVIOUS
import org.junit.Test
import kotlin.test.assertEquals

class MediaButtonsTest {

    @Test
    fun `english words settle it, wherever the buttons are`() {
        assertEquals(
            mapOf(PREVIOUS to 1, PLAY_PAUSE to 2, NEXT to 3),
            MediaButtons.find(listOf("Like", "Previous track", "Pause", "Next track", "Close"), listOf(2, 3, 4)),
        )
        assertEquals(mapOf(PLAY_PAUSE to 0, NEXT to 1), MediaButtons.find(listOf("Play", "Skip to next"), emptyList()))
    }

    @Test
    fun `in other languages the collapsed notification shows which three matter`() {
        assertEquals(
            mapOf(PREVIOUS to 1, PLAY_PAUSE to 2, NEXT to 3),
            MediaButtons.find(listOf("Нравится", "Назад", "Пауза", "Далее"), listOf(1, 2, 3)),
        )
        assertEquals(mapOf(PLAY_PAUSE to 1), MediaButtons.find(listOf("Zurück", "Anhalten", "Weiter"), listOf(1)))
    }

    @Test
    fun `without any hint the three in the middle count`() {
        assertEquals(mapOf(PREVIOUS to 1, PLAY_PAUSE to 2, NEXT to 3), MediaButtons.find(List(5) { "" }, emptyList()))
        assertEquals(mapOf(PREVIOUS to 0, PLAY_PAUSE to 1, NEXT to 2), MediaButtons.find(List(3) { "" }, emptyList()))
    }

    @Test
    fun `it does not guess when it could be anything`() {
        assertEquals(emptyMap(), MediaButtons.find(List(4) { "" }, emptyList()))
        assertEquals(emptyMap(), MediaButtons.find(listOf("a", "b"), listOf(0, 1)))
        assertEquals(emptyMap(), MediaButtons.find(emptyList(), listOf(0, 1, 2)))
    }
}
