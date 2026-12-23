package app.isle.settings.ui

import android.content.Context
import android.text.format.DateFormat
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.isle.core.IslandEvent
import app.isle.core.IslandState
import app.isle.core.IslandStore
import app.isle.core.mainActivity
import app.isle.design.IslandSprings
import app.isle.design.IslandTheme
import app.isle.design.IslandType
import app.isle.design.scheme
import app.isle.events.ActivityHub
import app.isle.events.ArtStore
import app.isle.events.DemoDirector
import app.isle.overlay.AnchorResolver
import app.isle.overlay.DisplayFacts
import app.isle.overlay.configurationFor
import app.isle.overlay.content.IslandEnvironment
import app.isle.overlay.content.LocalIslandEnvironment
import app.isle.overlay.content.shown
import app.isle.overlay.IslandScale
import app.isle.overlay.readDisplayFacts
import app.isle.overlay.scene.IslandAnchor
import app.isle.overlay.scene.IslandLayout
import app.isle.overlay.scene.IslandScene
import app.isle.overlay.scene.IslandSceneController
import app.isle.overlay.scene.SceneHost
import app.isle.settings.IsleSettings
import app.isle.settings.Outline
import app.isle.settings.Placement
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

/** Situations the preview can show at the touch of a button. */
enum class PreviewScene { EMPTY, MUSIC, TWO, CARD, ALERT }

/**
 * A second, private island for the settings screens: the same state machine, demo content and drawing
 * as the real one, connected to nothing on the device.
 */
@Stable
class PreviewStage(context: Context, private val scope: CoroutineScope, settings: () -> IsleSettings) {
    val store = IslandStore(scope)
    val art = ArtStore()
    val hub = ActivityHub(store, settings)
    val demo = DemoDirector(context, hub, art, scope).also(hub::register)

    var scene by mutableStateOf(PreviewScene.EMPTY)
        private set

    private var opening: Job? = null

    fun play(next: PreviewScene) {
        opening?.cancel()
        scene = next
        val wanted = when (next) {
            PreviewScene.EMPTY -> emptySet()
            PreviewScene.MUSIC, PreviewScene.CARD -> setOf(DemoDirector.Scene.MEDIA)
            PreviewScene.TWO -> setOf(DemoDirector.Scene.MEDIA, DemoDirector.Scene.TIMER)
            PreviewScene.ALERT -> setOf(DemoDirector.Scene.CHARGING)
        }
        store.dispatch(IslandEvent.Collapse)
        (demo.playing.value - wanted).forEach(demo::stop)
        // Alerts are over by themselves and have to be started again.
        for (scene in wanted) if (scene !in demo.playing.value || next == PreviewScene.ALERT) demo.play(scene)
        if (next == PreviewScene.CARD) {
            opening = scope.launch {
                store.model.first { it.state.mainActivity != null }
                delay(CARD_DELAY_MS)
                store.dispatch(IslandEvent.Expand())
            }
        }
    }

    /** Opens what is there, or closes it again. */
    fun tap() {
        val state = store.model.value.state
        store.dispatch(
            when (state) {
                is IslandState.Expanded -> IslandEvent.Collapse
                IslandState.Idle -> IslandEvent.OpenQuickActions
                else -> IslandEvent.Expand()
            },
        )
    }
}

@Composable
fun rememberPreviewStage(settings: IsleSettings, first: PreviewScene = PreviewScene.MUSIC): PreviewStage {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val latest by rememberUpdatedState(settings)
    val stage = remember(scope) { PreviewStage(context, scope) { latest } }
    LaunchedEffect(stage) { stage.play(first) }
    return stage
}

/** The top of this very phone, drawn to scale, with a working island in it. */
@Composable
fun IslandPreview(
    stage: PreviewStage,
    settings: IsleSettings,
    description: String,
    modifier: Modifier = Modifier,
    height: Dp = 208.dp,
) {
    val facts = rememberDisplayFacts()
    val density = LocalDensity.current
    val picture = remember(facts, settings.placements, settings.look.outline) {
        Picture.of(facts, settings.placements[facts.signature] ?: Placement(), settings.look.outline)
    }
    val shape = RoundedCornerShape(topStart = 44.dp, topEnd = 44.dp, bottomStart = 28.dp, bottomEnd = 28.dp)
    val scheme = MaterialTheme.colorScheme
    Box(
        modifier
            // Never much larger than life, however wide the window.
            .fillMaxWidth()
            .wrapContentWidth()
            .widthIn(max = PREVIEW_FRAME_DP.dp)
            .fillMaxWidth()
            .height(height)
            .clip(shape)
            .background(Brush.linearGradient(listOf(scheme.tertiaryContainer, scheme.primaryContainer, scheme.secondaryContainer)))
            .border(FrameWidth, scheme.outlineVariant, shape)
            .pointerInput(stage) { detectTapGestures { stage.tap() } }
            .clearAndSetSemantics { contentDescription = description }
            // The screen starts inside the frame. Otherwise it would cover a pill at the very top.
            .padding(FrameWidth),
    ) {
        // Everything inside is laid out in real pixels of this display and then scaled to fit.
        Box(
            Modifier.layout { measurable, constraints ->
                val scale = constraints.maxWidth / picture.anchor.screenWidth
                val placeable = measurable.measure(
                    Constraints.fixed(picture.anchor.screenWidth.roundToInt(), (constraints.maxHeight / scale).roundToInt()),
                )
                layout(constraints.maxWidth, constraints.maxHeight) {
                    placeable.placeWithLayer(0, 0) {
                        scaleX = scale
                        scaleY = scale
                        transformOrigin = TransformOrigin(0f, 0f)
                    }
                }
            },
        ) {
            StatusBar(with(density) { picture.anchor.statusBarHeight.toDp() }, scheme.onPrimaryContainer)
            PreviewIsland(stage, settings, picture.anchor, facts.scale)
            picture.hole?.let { Lens(it, picture.anchor.statusBarHeight) }
        }
    }
}

/** The part of the display that is shown. On tablets and in landscape, a phone-sized piece around the island. */
private class Picture(val anchor: IslandAnchor, val hole: Rect?) {
    companion object {
        fun of(facts: DisplayFacts, placement: Placement, outline: Outline): Picture {
            // Resolved for the whole display first, so the island behaves as it does in reality.
            val anchor = AnchorResolver.resolve(facts, placement, outline).copy(showIdle = true)
            if (facts.width <= PREVIEW_MAX_DP * facts.density) return Picture(anchor, facts.topCutout)
            val width = PREVIEW_WIDTH_DP * facts.density
            val left = (anchor.centerX - width / 2f).coerceIn(0f, facts.width - width)
            return Picture(
                anchor.copy(centerX = anchor.centerX - left, screenWidth = width),
                facts.topCutout?.translate(-left, 0f),
            )
        }
    }
}

@Composable
private fun PreviewIsland(stage: PreviewStage, settings: IsleSettings, anchor: IslandAnchor, scale: IslandScale) {
    val scope = rememberCoroutineScope()
    val own = remember(scale) { Density(scale.unit) }
    val fontScale = LocalDensity.current.fontScale
    val springs = remember(settings.motion) { IslandSprings(settings.motion.preset.scheme(), settings.motion.reduce) }
    val controller = remember(scope, own) { IslandSceneController(scope, SceneHost.Unbounded, own, springs) }
    LaunchedEffect(controller, springs) { controller.springs = springs }
    val layout = remember(anchor, scale) { IslandLayout(anchor, own, scale.minTouch) }
    LaunchedEffect(controller, layout) { controller.placeOn(layout) }
    LaunchedEffect(stage, layout, settings.activities) {
        stage.store.dispatch(settings.activities.configurationFor(layout))
    }
    LaunchedEffect(controller, stage) {
        stage.store.model.map { it.state to it.behind }.distinctUntilChanged()
            .collect { (state, behind) -> controller.show(state, behind) }
    }
    IslandTheme(settings.motion.preset) {
        val accent = MaterialTheme.colorScheme.primary
        val environment = remember(stage, settings.look, settings.motion.reduce, accent, scale) {
            IslandEnvironment(
                art = stage.art,
                accentMode = settings.look.accent,
                dynamicAccent = accent,
                keyline = settings.look.keyline,
                outline = settings.look.outline.shown(accent),
                reducedMotion = settings.motion.reduce,
                minTouch = (scale.minTouch / scale.unit).dp,
                perform = stage.hub::perform,
            )
        }
        CompositionLocalProvider(
            LocalIslandEnvironment provides environment,
            LocalContentColor provides Color.White,
            LocalDensity provides Density(scale.unit, fontScale),
        ) {
            // The scene puts its anchor in the middle of whatever it is given.
            IslandScene(controller, Modifier.offset { IntOffset((anchor.centerX - anchor.screenWidth / 2f).roundToInt(), 0) })
        }
    }
}

@Composable
private fun StatusBar(height: Dp, color: Color) {
    val time = rememberTimeOfDay()
    Row(
        Modifier.fillMaxWidth().height(height).padding(horizontal = 26.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(time, color = color, style = IslandType.Compact)
        Spacer(Modifier.weight(1f))
        Canvas(Modifier.width(24.dp).height(12.dp)) {
            val line = 1.6.dp.toPx()
            val body = Size(size.width - 3.dp.toPx(), size.height)
            drawRoundRect(color.copy(alpha = 0.55f), Offset(line / 2, line / 2), Size(body.width - line, body.height - line), CornerRadius(4.dp.toPx()), Stroke(line))
            drawRoundRect(color, Offset(line * 1.6f, line * 1.6f), Size((body.width - line * 3.2f) * 0.8f, body.height - line * 3.2f), CornerRadius(2.dp.toPx()))
            drawRoundRect(color.copy(alpha = 0.55f), Offset(body.width + 1.dp.toPx(), size.height * 0.33f), Size(2.dp.toPx(), size.height * 0.34f), CornerRadius(1.dp.toPx()))
        }
    }
}

/** The real camera is a hole in the picture. Here it gets a glint, so that it can be told from the pill. */
@Composable
private fun Lens(hole: Rect, statusBarHeight: Float) {
    Canvas(Modifier.fillMaxSize()) {
        val radius = minOf(hole.width, hole.height, statusBarHeight) / 2f
        val center = Offset(hole.center.x, hole.center.y.coerceAtMost(hole.bottom - radius))
        drawCircle(Color(0xFF15161B), radius, center)
        drawCircle(Color(0xFF2B2E3A), radius * 0.62f, center)
        drawCircle(Color(0xFF0B0C10), radius * 0.44f, center)
        drawCircle(Color(0x66AFC4FF), radius * 0.13f, center + Offset(-radius * 0.2f, -radius * 0.2f))
    }
}

/** "9:41", without "PM" like the real one. Wakes up once a minute while it can be seen. */
@Composable
private fun rememberTimeOfDay(): String {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    fun now(): String =
        LocalTime.now().format(DateTimeFormatter.ofPattern(if (DateFormat.is24HourFormat(context)) "H:mm" else "h:mm"))
    val time by produceState(now(), context, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                value = now()
                delay(MINUTE_MS - System.currentTimeMillis() % MINUTE_MS)
            }
        }
    }
    return time
}

/** The display these settings are shown on, as the overlay sees it. */
@Composable
fun rememberDisplayFacts(): DisplayFacts {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    return remember(configuration, context) { readDisplayFacts(context, context.display) }
}

/** The pill gets a moment to arrive before it opens. */
private const val CARD_DELAY_MS = 350L
private const val MINUTE_MS = 60_000L
private const val PREVIEW_FRAME_DP = 440
private val FrameWidth = 3.dp
private const val PREVIEW_MAX_DP = 500f
private const val PREVIEW_WIDTH_DP = 412f
