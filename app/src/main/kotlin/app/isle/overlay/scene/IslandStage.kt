package app.isle.overlay.scene

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.Density
import app.isle.core.Card
import app.isle.core.IslandModel
import app.isle.core.IslandState
import app.isle.core.LiveActivity
import app.isle.core.mainActivity
import app.isle.design.IslandSprings
import kotlinx.coroutines.CoroutineScope

/** Everything the stage needs to know about a model. Two models that look the same are equal here. */
data class StagePicture(
    val state: IslandState,
    val behind: List<LiveActivity>,
    val pill: IslandState,
    val pillBehind: List<LiveActivity>,
    val fan: List<LiveActivity>,
    val hangs: Set<String>,
    val edgesAboveCard: Int = 0,
)

val IslandModel.picture: StagePicture get() = StagePicture(state, behind, pill, pillBehind, fan, hangs, edgesAboveCard)

/**
 * The island with all of its parts.
 *
 * Usually there is only [main], which is the pill and turns into a card. With several activities that card
 * hangs below the camera, and up to two kinds of further parts join it: a [pill] with whatever is not open,
 * and [cards] for the others once they are fanned out. Each part is a scene of its own, black on black, so
 * where they touch they look like one.
 */
@Stable
class IslandStage(
    private val scope: CoroutineScope,
    host: SceneHost,
    private val density: Density,
    springs: IslandSprings,
) {
    private val shared = SharedHost(host)

    val main = IslandSceneController(scope, shared.lane(), density, springs)
    val pill = IslandSceneController(scope, shared.lane(), density, springs, IslandSceneController.Role.PILL)

    /** From top to bottom, and those on their way out. */
    val cards = mutableStateListOf<IslandSceneController>()

    private val scenes get() = listOf(main, pill) + cards

    var springs: IslandSprings = springs
        set(next) {
            field = next
            scenes.forEach { it.springs = next }
        }

    val layout: IslandLayout? get() = main.layout

    fun placeOn(next: IslandLayout) = scenes.forEach { it.placeOn(next) }

    fun show(next: StagePicture) {
        main.hanging = next.hangs
        main.edgesAbove = next.edgesAboveCard
        main.show(next.state, next.behind)
        pill.show(next.pill, next.pillBehind)
        fanOut(next.fan)
    }

    private fun fanOut(fan: List<LiveActivity>) {
        var above = main
        for (activity in fan) {
            val card = cards.firstOrNull { it.cardId == activity.id } ?: add(activity.id)
            card.above = above
            card.show(IslandState.Expanded(Card.Activity(activity)))
            above = card
        }
        val open = fan.mapTo(HashSet()) { it.id }
        for (card in cards) if (card.cardId !in open) {
            // It slips back under the first card, and leaves from there.
            card.above = main
            card.show(IslandState.Hidden)
        }
    }

    private fun add(id: String): IslandSceneController {
        val lane = shared.lane()
        val card = IslandSceneController(scope, lane, density, springs, IslandSceneController.Role.CARD, cardId = id)
        layout?.let(card::placeOn)
        card.onRest = {
            if (card.state is IslandState.Hidden) {
                cards.remove(card)
                shared.drop(lane)
            }
        }
        cards += card
        return card
    }

    /** What lies at this position, in [Frame] coordinates. */
    fun hitTest(x: Float, y: Float): Hit {
        for (card in cards) if (card.isAt(x, y)) return Hit(card, Hit.Place.FAN, card.state.mainActivity)
        val onPill = pill.state !is IslandState.Hidden && pill.isAt(x, y)
        val scene = if (onPill) pill else main
        val state = scene.state
        val activity =
            if (state is IslandState.Split && scene.hitTest(x, y) == HitTarget.BUBBLE) state.bubble else state.mainActivity
        return Hit(scene, if (onPill) Hit.Place.PILL else Hit.Place.MAIN, activity)
    }

    class Hit(val scene: IslandSceneController, val place: Place, val activity: LiveActivity?) {
        enum class Place {
            /** The island as such: the only pill, or the first card. */
            MAIN,

            /** The pill above an open card. */
            PILL,

            /** One of the further cards. */
            FAN,
        }
    }

    fun describe(): String = "${main.describe()}; pill ${pill.state::class.simpleName}, cards ${cards.size}, ${cards.map { it.restingFrame }}"
}

/** Draws all parts of the island. The pill comes last, because it has to stay readable. */
@Composable
fun StageScene(stage: IslandStage, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize()) {
        for (card in stage.cards.reversed()) key(card.cardId) { IslandScene(card) }
        IslandScene(stage.main)
        IslandScene(stage.pill)
    }
}

/**
 * Lets several scenes live in one window.
 *
 * The window has to be large enough for all of them at any time, and may only shrink when the last one
 * has come to rest.
 */
internal class SharedHost(private val real: SceneHost) {
    private val bounds = LinkedHashMap<SceneHost, SceneBounds>()
    private val moving = HashSet<SceneHost>()

    fun lane(): SceneHost = object : SceneHost {
        override suspend fun reserve(bounds: SceneBounds) {
            this@SharedHost.bounds[this] = bounds
            moving += this
            real.reserve(all())
        }

        override fun settle(bounds: SceneBounds) {
            this@SharedHost.bounds[this] = bounds
            moving -= this
            settleAll()
        }
    }

    fun drop(lane: SceneHost) {
        bounds -= lane
        moving -= lane
        settleAll()
    }

    private fun settleAll() {
        if (moving.isEmpty()) real.settle(all())
    }

    private fun all(): SceneBounds {
        val drawn = bounds.values.map { it.drawn }.filterNot { it.isEmpty }
        return SceneBounds(
            drawn = drawn.reduceOrNull { a, b ->
                Rect(minOf(a.left, b.left), minOf(a.top, b.top), maxOf(a.right, b.right), maxOf(a.bottom, b.bottom))
            } ?: Rect.Zero,
            touch = bounds.values.flatMap { it.touch },
        )
    }
}
