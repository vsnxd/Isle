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
}
