package app.isle.overlay.scene

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.FrameRateCategory
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.preferredFrameRate
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import app.isle.core.IslandState
import app.isle.core.mainActivity
import app.isle.overlay.content.ActivityCard
import app.isle.overlay.content.HeroArt
import app.isle.overlay.content.HeroBaseSize
import app.isle.overlay.content.LocalIslandEnvironment
import app.isle.overlay.content.QuickActionsCard
import app.isle.overlay.content.SidesLead
import app.isle.overlay.content.SidesTrail
import app.isle.overlay.content.accentOf
import app.isle.overlay.content.edgeOf
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/**
 * The island itself: one black silhouette with content clipped inside it.
 *
 * Content is laid out once at its final size and only moved, scaled and clipped while the island
 * changes shape, so a morph costs drawing time and nothing else.
 */
@Composable
fun IslandScene(controller: IslandSceneController, modifier: Modifier = Modifier) {
    LaunchedEffect(controller) { controller.run() }

    val environment = LocalIslandEnvironment.current
    val silhouette = remember { Path() }
    val outline = remember { Path() }
    val edge = remember { Path() }
    val keyline = environment.keyline

    Box(
        modifier
            .fillMaxSize()
            // Asks for the panel's top rate, but only in frames where something actually moved.
            .preferredFrameRate(FrameRateCategory.High)
            .graphicsLayer {
                val presence = controller.presenceValue
                if (controller.springs.reduced || controller.role == IslandSceneController.Role.CARD) {
                    alpha = presence.coerceIn(0f, 1f)
                    return@graphicsLayer
                }
                val scale = lerp(0.2f, 1f, presence).coerceAtLeast(0f)
                alpha = smoothstep(0f, 0.3f, presence)
                scaleX = scale
                scaleY = scale
                val camera = controller.layout?.anchor?.camera
                if (camera != null && size.height > 0f) {
                    transformOrigin = TransformOrigin(0.5f, camera.centerY / size.height)
                }
            }
            .drawWithContent {
                val originX = size.width / 2f
                val blend = controller.blendValue
                controller.buildSilhouette(silhouette, originX)
                controller.cover?.let {
                    edge.rewind()
                    edge.addSmoothRoundRect(it.toRect().translate(originX, 0f), it.corner)
                    drawPath(edge, Color.Black)
                }
                for ((frame, activity) in controller.stackFrames()) {
                    edge.rewind()
                    edge.addSmoothRoundRect(frame.toRect().translate(originX, 0f), frame.corner)
                    drawPath(edge, environment.edgeOf(activity))
                    // Keeps the rims apart, whatever colours meet.
                    drawPath(edge, Color.Black, style = Stroke(1.dp.toPx()))
                }
                val accent = controller.state.mainActivity?.let { environment.accentOf(it) }
                if (keyline && accent != null) {
                    drawPath(silhouette, accent.copy(alpha = 0.34f * blend), style = Stroke(1.6.dp.toPx()))
                }
                drawPath(silhouette, Color.Black, alpha = blend)
                if (blend < 1f) {
                    controller.buildOutline(outline, originX)
                    drawPath(outline, Color.Black, alpha = 1f - blend)
                    clipPath(outline) { drawPath(silhouette, Color.Black) }
                }
                clipPath(silhouette) { this@drawWithContent.drawContent() }
            },
    ) {
        for (slot in controller.slots) {
            key(slot.key) {
                SlotReveal(slot, controller)
                when (slot.key) {
                    is SlotKey.Sides -> SidesSlot(slot, slot.key.wide, controller)
                    is SlotKey.ActivityCard -> CardSlot(slot, controller) {
                        val banner = slot.key.banner
                        slot.activity?.let { ActivityCard(it, banner, cardInsets(controller, banner, controller.isHanging(slot.key))) }
                    }
                    SlotKey.QuickActions -> CardSlot(slot, controller) {
                        QuickActionsCard(cardInsets(controller, banner = false, hangs = false))
                    }
                }
            }
        }
        for (hero in controller.heroes) {
            key(hero.id) { HeroLayer(hero, controller) }
        }
        // Only the island itself is ever empty. The pill above a card is not, even if all cards are open.
        environment.outline?.takeIf { controller.role == IslandSceneController.Role.MAIN }?.let { look ->
            OutlineRing(look, controller, controller.springs.reduced) { ring ->
                Modifier.islandLayer(ring.constraints) {
                    val place = ring.place
                    alpha = place?.alpha ?: 0f
                    if (place == null) return@islandLayer
                    translationX = place.center.x - size.width / 2f
                    translationY = place.center.y - size.height / 2f
                    scaleX = place.scaleX
                    scaleY = place.scaleY
                }
            }
        }
    }
}

/** Free space a card has to respect at its top edge, in pixels. */
data class CardInsets(
    /** Where text in the middle of the card may start. */
    val center: Float,
    /** Where the artwork on the left starts. */
    val start: Float,
    /** Where something on the right may start. */
    val end: Float,
)

@Composable
private fun cardInsets(controller: IslandSceneController, banner: Boolean, hangs: Boolean): CardInsets {
    val layout = controller.layout
    val density = LocalDensity.current
    return remember(layout, density, banner, hangs) {
        val plain = with(density) { (if (banner) 14.dp else 18.dp).toPx() }
        val band = layout?.cameraBand ?: 0f
        if (hangs) return@remember CardInsets(plain, plain, plain)
        when (layout?.anchor?.camera?.side) {
            CameraSide.CENTER -> CardInsets(center = maxOf(band, plain), start = plain, end = plain)
            // The whole row moves below a corner camera, so that artwork and text stay on one line.
            CameraSide.START, CameraSide.END -> maxOf(band, plain).let { CardInsets(it, it, it) }
            CameraSide.NONE, null -> CardInsets(plain, plain, plain)
        }
    }
}

/** Fades content in just after the container starts to move, and out just before. */
@Composable
private fun SlotReveal(slot: Slot, controller: IslandSceneController) {
    // With reduced motion the controller swaps all content at once.
    if (controller.springs.reduced) return
    LaunchedEffect(slot.active, slot.scrubbed) {
        if (slot.scrubbed) return@LaunchedEffect
        if (slot.active) {
            if (slot.reveal.value == 0f) delay(IslandSceneController.CONTENT_LAG_MS)
            slot.reveal.animateTo(1f, controller.springs.fade())
        } else {
            slot.reveal.animateTo(0f, controller.springs.fadeOut())
            controller.slots.remove(slot)
        }
    }
}

@Composable
private fun SidesSlot(slot: Slot, wide: Boolean, controller: IslandSceneController) {
    val layout = controller.layout ?: return
    val activity = slot.activity ?: return
    val withBubble = controller.state is IslandState.Split
    val density = LocalDensity.current
    // The pill cannot grow past the status bar, so its text stops growing at 130 %.
    val capped = remember(density) { Density(density.density, density.fontScale.coerceAtMost(1.3f)) }

    CompositionLocalProvider(LocalDensity provides capped) {
        Box(
            Modifier.islandLayer(
                constraints = Constraints(maxWidth = layout.maxLeadWidth().roundToInt()),
                onMeasured = { width, _ -> slot.leadWidth = width.toFloat() },
            ) {
                val frame = controller.frame
                translationX = frame.left + layout.leadOffset()
                translationY = frame.centerY - size.height / 2f
                revealed(slot, controller)
            },
        ) { SidesLead(activity, wide) }

        Box(
            Modifier.islandLayer(
                constraints = Constraints(maxWidth = layout.maxTrailWidth(withBubble).roundToInt()),
                onMeasured = { width, _ -> slot.trailWidth = width.toFloat() },
            ) {
                val frame = controller.frame
                translationX = frame.right - layout.trailInset() - size.width
                translationY = frame.centerY - size.height / 2f
                revealed(slot, controller)
            },
        ) { SidesTrail(activity, wide) }
    }
}

@Composable
private fun CardSlot(slot: Slot, controller: IslandSceneController, content: @Composable () -> Unit) {
    val layout = controller.layout ?: return
    Box(
        Modifier.islandLayer(
            constraints = Constraints.fixedWidth(layout.cardWidth.roundToInt()),
            onMeasured = { _, height -> slot.cardHeight = height.toFloat() },
        ) {
            val frame = controller.frame
            // Tied to the container: content grows with the card and shares its overshoot.
            val fit = (frame.width / size.width).coerceIn(0.4f, 1.05f)
            val zoom = lerp(0.72f, 1f, fit)
            translationX = frame.centerX - size.width / 2f
            translationY = frame.top
            transformOrigin = TransformOrigin(0.5f, 0f)
            revealed(slot, controller, zoom)
        },
    ) { CompositionLocalProvider(LocalHeroTop provides { slot.heroTop = it }) { content() } }
}

@Composable
private fun HeroLayer(hero: Hero, controller: IslandSceneController) {
    val isReduced = controller.springs.reduced
    if (!isReduced) {
        LaunchedEffect(hero.active) {
            if (hero.active) {
                if (hero.reveal.value == 0f) delay(IslandSceneController.CONTENT_LAG_MS)
                hero.reveal.animateTo(1f, controller.springs.fade())
            } else {
                hero.reveal.animateTo(0f, controller.springs.fadeOut())
                controller.heroes.remove(hero)
            }
        }
    }
    val base = with(LocalDensity.current) { HeroBaseSize.roundToPx() }
    Box(
        Modifier.islandLayer(constraints = Constraints.fixed(base, base)) {
            val origin = controller.origin(controller.carrierOf(hero))
            val box = hero.box.value
            val reveal = hero.reveal.value
            val scale = box.size / size.width * if (isReduced) 1f else lerp(0.5f, 1f, reveal)
            translationX = origin.x + box.x - size.width / 2f
            translationY = origin.y + box.y - size.height / 2f
            scaleX = scale
            scaleY = scale
            alpha = reveal * controller.veilValue
            renderEffect = if (isReduced) null else blurFor(reveal, 10.dp.toPx())
        },
    ) { HeroArt(hero.activity) }
}

/** Opacity, scale, blur and slide shared by everything that comes and goes. */
private fun GraphicsLayerScope.revealed(slot: Slot, controller: IslandSceneController, zoom: Float = 1f) {
    val reveal = slot.reveal.value
    val scale = lerp(0.86f, 1f, reveal) * zoom
    alpha = reveal * controller.veilValue
    if (controller.springs.reduced) return
    scaleX = scale
    scaleY = scale
    translationX += slot.enterFrom * (1f - reveal) * 26.dp.toPx()
    renderEffect = blurFor(reveal, 9.dp.toPx())
}

/** Blur needs Android 12. Earlier versions ignore the effect and still get the fade and scale. */
private fun blurFor(reveal: Float, maxRadius: Float): BlurEffect? {
    val radius = (1f - reveal) * maxRadius
    return if (radius < 0.6f) null else BlurEffect(radius, radius, TileMode.Decal)
}

/**
 * Measures content on its own terms, whatever size the window has at the moment, and places it in a
 * layer whose origin is the centre of the top edge. Those are [Frame] coordinates, so [block] can use
 * frames as they are.
 */
private fun Modifier.islandLayer(
    constraints: Constraints,
    onMeasured: (width: Int, height: Int) -> Unit = { _, _ -> },
    block: GraphicsLayerScope.() -> Unit,
): Modifier = layout { measurable, parent ->
    val placeable = measurable.measure(constraints)
    onMeasured(placeable.width, placeable.height)
    layout(parent.maxWidth, parent.maxHeight) {
        placeable.placeWithLayer(parent.maxWidth / 2, 0, layerBlock = block)
    }
}
