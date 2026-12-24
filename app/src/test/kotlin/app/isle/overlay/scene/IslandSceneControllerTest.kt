package app.isle.overlay.scene

import androidx.compose.material3.MotionScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.Density
import app.isle.design.IslandSprings
import app.isle.overlay.AnchorResolver
import app.isle.overlay.DisplayFacts
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Test
import kotlin.test.assertEquals

class IslandSceneControllerTest {

    private val density = Density(2.625f)
    private val anchor = AnchorResolver.resolve(
        DisplayFacts(1080, 2400, density.density, 121, Rect(501f, 44f, 579f, 122f)),
    )
    private val controller = IslandSceneController(
        TestScope(), SceneHost.Unbounded, density, IslandSprings(MotionScheme.expressive()),
    ).apply { placeOn(IslandLayout(anchor, density)) }

    /**
     * Layer blocks read the frames. If that applied pending changes, Compose would run other layer
     * blocks in between and the content would jump, see [IslandSceneController.frame].
     */
    @Test
    fun `reading the frames leaves pending changes alone`() {
        var unrelated by mutableIntStateOf(0)
        Snapshot.sendApplyNotifications()
        var applied = 0
        val observer = Snapshot.registerApplyObserver { _, _ -> applied++ }
        try {
            unrelated++
            controller.frame
            controller.bubbleFrame
            assertEquals(0, applied)

            Snapshot.sendApplyNotifications()
            assertEquals(1, applied, "the change was waiting all along")
        } finally {
            observer.dispose()
        }
    }

    @Test
    fun `scenes share a window that is large enough for all and shrinks with the last one`() = runTest {
        val calls = ArrayList<Pair<String, SceneBounds>>()
        val shared = SharedHost(object : SceneHost {
            override suspend fun reserve(bounds: SceneBounds) { calls += "reserve" to bounds }
            override fun settle(bounds: SceneBounds) { calls += "settle" to bounds }
        })
        fun box(top: Float, bottom: Float) = Rect(0f, top, 100f, bottom).let { SceneBounds(it, listOf(it)) }
        val nothing = SceneBounds(Rect.Zero, emptyList())
        val pill = shared.lane()
        val card = shared.lane()

        pill.reserve(box(0f, 50f))
        card.reserve(box(60f, 400f))
        assertEquals("reserve" to SceneBounds(Rect(0f, 0f, 100f, 400f), box(0f, 50f).touch + box(60f, 400f).touch), calls.last())

        pill.settle(box(0f, 40f))
        assertEquals("reserve", calls.last().first, "the card still moves")
        card.settle(nothing)
        assertEquals("settle" to box(0f, 40f), calls.last())
        shared.drop(card)
        pill.settle(nothing)
        assertEquals("settle" to nothing, calls.last())
    }
}
