package app.isle.events

import org.junit.Test
import kotlin.test.assertEquals

class LiveUpdatesTest {

    @Test
    fun `one line turns the switch of every app, by user id`() {
        assertEquals(
            "adb shell \"appops set --uid com.example.a POST_PROMOTED_NOTIFICATIONS ignore; " +
                "appops set --uid com.example.b POST_PROMOTED_NOTIFICATIONS ignore\"",
            LiveUpdates.command(listOf("com.example.a", "com.example.b"), show = false),
        )
    }

    @Test
    fun `and back on again`() {
        assertEquals(
            "adb shell \"appops set --uid com.example.a POST_PROMOTED_NOTIFICATIONS allow\"",
            LiveUpdates.command(listOf("com.example.a"), show = true),
        )
    }
}
