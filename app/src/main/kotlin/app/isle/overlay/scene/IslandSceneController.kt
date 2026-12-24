package app.isle.overlay.scene

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import app.isle.core.ActivityContent
import app.isle.core.Card
import app.isle.core.IslandState
import app.isle.core.LiveActivity
import app.isle.core.mainActivity
import app.isle.design.IslandSprings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * Turns [IslandState] into motion.
 *
 * Every value that moves is an [Animatable] driven by a spring. Springs can be interrupted at any
 * moment and the next one starts with the speed the last one had, so taps, drags and incoming
 * activities can overlap freely. The values are only read while drawing or placing layers. A running
 * animation therefore never recomposes or measures anything.
 *
 * Must be used from the main thread. [scope] has to carry a frame clock.
 */
@Stable
class IslandSceneController(
    private val scope: CoroutineScope,
    private val host: SceneHost,
    private val density: Density,
    springs: IslandSprings,
    val role: Role = Role.MAIN,
    /** The activity whose card this is, for [Role.CARD]. */
    val cardId: String? = null,
) {
    enum class Role {
        /** The island itself: a pill that opens into a card. */
        MAIN,

        /** The pill above an open card. */
        PILL,

        /** A further card. It comes out from under the first one and goes back there. */
        CARD,
    }

    var springs by mutableStateOf(springs)

    var layout by mutableStateOf<IslandLayout?>(null)
        private set

    var state by mutableStateOf<IslandState>(IslandState.Hidden)
        private set

    /** Activities whose card hangs below the pill instead of around the camera. See [IslandStage]. */
    var hanging by mutableStateOf<Set<String>>(emptySet())

    /** How many edges of a stack come out of the pill above a hanging card. It keeps clear of them. */
    var edgesAbove by mutableIntStateOf(0)

    /** For [Role.CARD]: the card it hangs below. */
    var above by mutableStateOf<IslandSceneController?>(null)

    /** Called whenever all motion has ended. */
    var onRest: () -> Unit = {}

    /** Activities under the one on show, whose edges peek out below it. Empty unless they are stacked. */
    var behind by mutableStateOf<List<LiveActivity>>(emptyList())
        private set

    /** The same, but kept while the last edge slides back in. */
    private var edges by mutableStateOf<List<LiveActivity>>(emptyList())

    /** How many edges are out. */
    private val pile = Animatable(0f)

    /** Content currently composed, oldest first. */
    val slots = mutableStateListOf<Slot>()

    val heroes = mutableStateListOf<Hero>()

    private val size = Animatable(BodySize.Zero, BodySize.Converter, BodySize.Threshold)
    private val place = Animatable(Offset.Zero, Offset.VectorConverter, Offset(0.4f, 0.4f))
    private val bubble = Animatable(BubbleShape(0f, 0f), BubbleShape.Converter, BubbleShape.Threshold)
    private val pull = Animatable(Offset.Zero, Offset.VectorConverter, Offset(0.4f, 0.4f))
    private val nudge = Animatable(Offset.Zero, Offset.VectorConverter, Offset(0.3f, 0.3f))
    private val press = Animatable(0f)
    private val presence = Animatable(0f)

    // Only used with reduced motion, where fades replace the morph. See swap().

    /** Visibility of all content together. */
    private val veil = Animatable(1f)

    /** From the shape in [outline], at 0, to the one the island has now. */
    private val blend = Animatable(1f)
    private val outline = Path()

    /** While content fades out. Whatever the target is once it is gone is what comes next. */
    private var isClearing = false

    private var target: Target? by mutableStateOf(null)

    /** Motions under way. They overlap whenever one interrupts another. */
    private var motions = 0
    private var snapNext = true
    private var drag: Drag? = null
    private var switchDirection = 0f

    private data class Target(
        val frame: Frame,
        val bubble: BubbleShape,
        val present: Boolean,
        /** With reduced motion: which content is shown where. A morph only cares about the shape. */
        val picture: Any? = null,
        /** Only here so that artwork moves along when the text beside it changes. */
        val heroTop: Float? = null,
    )

    /** Follows changes in state, display and measured content. Runs until cancelled. */
    suspend fun run() {
        snapshotFlow { computeTarget() }.collectLatest { next ->
            if (next != null && drag !is Drag.Morph) moveTo(next)
        }
    }

    // region Input from the outside

    fun show(next: IslandState, under: List<LiveActivity> = emptyList()) {
        stack(under)
        if (next == state) return
        state = next
        val key = next.slotKey()
        slots.forEach {
            if (it.key != key) {
                it.active = false
                it.scrubbed = false
            }
        }
        if (key != null) {
            val slot = slots.firstOrNull { it.key == key }
                ?: Slot(key, null).also {
                    it.enterFrom = switchDirection
                    slots += it
                }
            slot.activity = next.mainActivity
            slot.active = true
            slot.scrubbed = false
        }
        switchDirection = 0f
        syncHeroes()
        if (drag == null) undim()
    }

    private fun stack(under: List<LiveActivity>) {
        val before = behind.size
        behind = under
        if (under.size >= before || under.isNotEmpty()) edges = under + edges.drop(under.size)
        if (under.size == before) return
        scope.launch {
            val count = under.size.toFloat()
            if (springs.reduced) pile.snapTo(count) else pile.animateTo(count, springs.quick(0.01f))
        }
    }

    fun placeOn(next: IslandLayout) {
        val previous = layout
        if (previous?.anchor == next.anchor && previous.minTouch == next.minTouch) return
        // Coordinates are relative to the anchor. When that moves, animating between the old and
        // the new numbers would send the island across the screen.
        if (previous == null || previous.anchor.centerX != next.anchor.centerX ||
            previous.anchor.screenWidth != next.anchor.screenWidth
        ) {
            snapNext = true
        }
        layout = next
        syncHeroes()
    }

    /** Content of the next slot slides in from this side. -1 is left, 1 is right. */
    fun hintSwitch(direction: Float) {
        switchDirection = direction
    }

    /** Small upward hop that confirms scroll to top. */
    fun blip() = kick(Offset(0f, -dp(210f)), damping = 0.42f, stiffness = 620f)

    /** Quick shake of the head: there was nothing to do. */
    fun shake() = kick(Offset(dp(330f), 0f), damping = 0.2f, stiffness = 1_300f)

    private fun kick(velocity: Offset, damping: Float, stiffness: Float) {
        val current = target?.takeIf { it.present } ?: return
        if (springs.reduced) return
        launchMotion {
            host.reserve(motionBounds(current, slack = 14f))
            nudge.animateTo(
                Offset.Zero,
                spring(damping, stiffness, Offset(0.3f, 0.3f)),
                initialVelocity = velocity,
            )
        }
    }

    // endregion

    // region What is drawn now

    /**
     * The pill or card, including press and drag.
     *
     * Calculated on every read on purpose. Reading a derived state can apply pending changes on the
     * spot, which runs other layer blocks in the middle of the one that asked. Compose lends the same
     * scope object to all of them, so that block would go on with the size of another layer.
     */
    val frame: Frame
        get() {
            val body = size.value
            val origin = place.value
            val squash = press.value
            val stretch = pull.value
            val isPill = body.corner >= body.height / 2f - 1f

            var width = body.width * (1f + (if (isPill) 0.035f else -0.014f) * squash)
            var height = body.height * (1f - (if (isPill) 0.075f else 0.014f) * squash)
            var top = origin.y + (body.height - height) / 2f
            var centerX = origin.x

            if (stretch.y > 0f) {
                // Pulled down: longer and a little slimmer, as if it kept its volume.
                height += stretch.y
                width *= 1f - 0.10f * (stretch.y / (stretch.y + body.height))
            } else if (stretch.y < 0f) {
                val squeeze = minOf(-stretch.y, body.height * 0.45f)
                height -= squeeze * 0.55f
                top -= squeeze * 0.12f
                width *= 1f + 0.06f * (squeeze / body.height)
            }
            if (stretch.x != 0f) {
                centerX += stretch.x * 0.82f
                width += abs(stretch.x) * 0.36f
                val thinner = minOf(abs(stretch.x) * 0.05f, height * 0.12f)
                height -= thinner
                top += thinner / 2f
            }

            val shift = nudge.value
            val hop = abs(shift.y) * 0.25f
            return Frame(
                centerX = centerX + shift.x,
                top = top + shift.y,
                width = width + hop,
                height = (height - hop * 0.5f).coerceAtLeast(0f),
                corner = if (isPill) maxOf(body.corner, height) else body.corner,
            )
        }

    /**
     * The edges of a stack, lowest first: the same shape as the island, a little narrower and lower each
     * time, so that only a rim shows once the island is drawn on top.
     */
    fun stackFrames(): List<Pair<Frame, LiveActivity>> {
        val out = pile.value
        if (out <= 0.01f) return emptyList()
        val body = frame
        return edges.withIndex().reversed().mapNotNull { (index, activity) ->
            val shown = (out - index).coerceIn(0f, 1.15f)
            if (shown <= 0.01f) return@mapNotNull null
            val step = (index + shown)
            val narrower = (dp(STACK_INSET_DP) * step).coerceAtMost(body.width / 4f)
            body.copy(top = body.top + dp(STACK_RIM_DP) * step, width = body.width - 2f * narrower) to activity
        }
    }

    /**
     * Keeps the camera black while the island is somewhere else: around a card that hangs below the pill,
     * and all the way there. Null while the island covers the camera itself.
     */
    val cover: Frame?
        get() {
            val layout = layout ?: return null
            if (role != Role.MAIN || layout.anchor.camera.side == CameraSide.NONE) return null
            return layout.idle.takeIf { frame.top > it.top + 1f }
        }

    /** True for a card that has the camera above it rather than in it. */
    fun isHanging(key: SlotKey): Boolean =
        role == Role.CARD || key is SlotKey.ActivityCard && !key.banner && key.id in hanging

    private fun cardTop(layout: IslandLayout, key: SlotKey): Float = when {
        role == Role.CARD -> (above?.restingFrame?.bottom ?: layout.hangingTop) + layout.cardGap
        isHanging(key) -> layout.hangingTop + edgesAbove * dp(STACK_RIM_DP)
        else -> layout.idle.top
    }

    /** Where the outline around the camera is drawn. Null once the island has grown out of its empty shape. */
    internal val ringPlace: RingPlace?
        get() {
            val anchor = layout?.anchor ?: return null
            val body = size.value
            val idle = anchor.idle
            val grown = maxOf(body.width - idle.width, body.height - idle.height)
            val alpha = 1f - smoothstep(dp(1f), dp(14f), grown)
            if (alpha <= 0f || body.width <= 0f || body.height <= 0f) return null
            val now = frame
            val rest = place.value
            // Only what pressing, pulling and nudging add. The camera itself does not move.
            val shift = Offset(now.centerX - rest.x, now.centerY - rest.y - body.height / 2f)
            return RingPlace(Offset(idle.centerX, idle.centerY) + shift, now.width / body.width, now.height / body.height, alpha)
        }

    /** Where the bubble is, also while the pill still hides it. */
    private val bubblePlace: Frame?
        get() {
            val layout = layout ?: return null
            val shape = bubble.value
            val body = frame
            val side = layout.bubbleSide
            val edge = if (side > 0f) body.right else body.left
            val diameter = shape.diameter * (1f - 0.05f * press.value)
            val lane = minOf(body.height, layout.compactHeight)
            return Frame(
                centerX = edge + side * (shape.gap + diameter / 2f),
                top = body.top + (lane - diameter) / 2f,
                width = diameter,
                height = diameter,
                corner = diameter / 2f,
            )
        }

    /** The bubble, or null while it is swallowed by the pill. */
    val bubbleFrame: Frame?
        get() {
            val layout = layout ?: return null
            val shape = bubble.value
            return if (shape.gap <= -layout.bubbleDiameter * 0.92f || shape.diameter <= 1f) null else bubblePlace
        }

    /** Where the pill or card comes to rest. Null while it is off screen. */
    val restingFrame: Frame? get() = target?.takeIf { it.present }?.frame

    /** 1 is on screen, 0 is tucked behind the camera. */
    val presenceValue: Float get() = presence.value

    val veilValue: Float get() = veil.value

    /** Below 1 the island is still turning from an earlier shape, see [buildOutline], into this one. */
    val blendValue: Float get() = blend.value

    /** Adds the whole silhouette to [path], shifted by [originX]. */
    fun buildSilhouette(path: Path, originX: Float) {
        path.rewind()
        val body = frame
        if (body.width <= 0f || body.height <= 0f) return
        path.addSmoothRoundRect(body.toRect().translate(originX, 0f), body.corner)

        val satellite = bubbleFrame ?: return
        val layout = layout ?: return
        path.addSmoothRoundRect(satellite.toRect().translate(originX, 0f), satellite.corner)

        val strength = 1f - smoothstep(0f, layout.restingBubbleGap * 0.86f, bubble.value.gap)
        val radius = minOf(body.corner, body.height / 2f, layout.compactHeight / 2f)
        val end = if (layout.bubbleSide > 0f) body.right - radius else body.left + radius
        gooNeck(
            center1 = Offset(end + originX, satellite.centerY),
            radius1 = radius,
            center2 = Offset(satellite.centerX + originX, satellite.centerY),
            radius2 = satellite.width / 2f,
            strength = strength,
        )?.let(path::addNeck)
    }

    /** Puts the silhouette the island had before the last swap into [path], shifted by [originX]. */
    fun buildOutline(path: Path, originX: Float) {
        path.rewind()
        path.addPath(outline, Offset(originX, 0f))
    }

    /** Whether this part of the island is what a finger at this position means. */
    fun isAt(x: Float, y: Float): Boolean = target?.let(::touchRects).orEmpty().any { it.contains(Offset(x, y)) }

    /** Which part of the island is at this position, in [Frame] coordinates. */
    fun hitTest(x: Float, y: Float): HitTarget {
        val rects = target?.let(::touchRects).orEmpty()
        val onBubble = rects.size > 1 && rects[1].contains(Offset(x, y))
        return if (onBubble) HitTarget.BUBBLE else HitTarget.MAIN
    }

    // endregion

    // region Targets

    private fun computeTarget(): Target? {
        val layout = layout ?: return null
        val merged = mergedBubble(layout)
        val picture = if (springs.reduced) state.picture() else null
        return when (val current = state) {
            IslandState.Hidden -> Target(above?.restingFrame ?: layout.idle, merged, present = false, picture)
            IslandState.Idle -> Target(layout.idle, merged, present = layout.anchor.showIdle, picture)
            else -> {
                val slot = slots.lastOrNull { it.active } ?: return null
                val frame = slot.frameIn(layout, cardTop(layout, slot.key)) ?: return null
                val shape =
                    if (current is IslandState.Split) {
                        BubbleShape(layout.restingBubbleGap, layout.bubbleDiameter)
                    } else {
                        merged
                    }
                Target(frame, shape, present = true, picture, slot.heroTop.takeUnless { it.isNaN() })
            }
        }
    }

    /** Tells content apart, whatever its live details such as a countdown say at the moment. */
    private fun IslandState.picture(): Any = slotKey() to (this as? IslandState.Split)?.bubble?.id

    private fun mergedBubble(layout: IslandLayout) =
        BubbleShape(gap = -layout.bubbleDiameter, diameter = layout.bubbleDiameter * 0.6f)

    private fun touchRects(target: Target): List<Rect> {
        val layout = layout ?: return emptyList()
        if (!target.present) return emptyList()
        val minTouch = layout.minTouch
        val body = target.frame
        val isPill = body.height < minTouch
        val spare = if (isPill) ((minTouch - body.width) / 2f).coerceAtLeast(0f) else 0f
        val bottom = maxOf(body.bottom, minTouch)
        // Reaches up to the screen edge, because fingers aiming for the camera land high. Not so where the
        // pill is in between.
        val top = if (body.top > layout.idle.top + 1f && !isPill) body.top else 0f
        val main = Rect(body.left - spare, top, body.right + spare, bottom)
        if (target.bubble.gap <= 0f) return listOf(main)

        val near = target.bubble.gap / 2f
        val far = maxOf(target.bubble.gap + target.bubble.diameter, minTouch - near)
        val satellite =
            if (layout.bubbleSide > 0f) Rect(body.right + near, 0f, body.right + far, bottom)
            else Rect(body.left - far, 0f, body.left - near, bottom)
        return if (layout.bubbleSide > 0f) {
            listOf(main.copy(right = body.right + near), satellite)
        } else {
            listOf(main.copy(left = body.left - near), satellite)
        }
    }

    private fun drawnRect(target: Target): Rect {
        val layout = layout ?: return Rect.Zero
        if (!target.present) return Rect.Zero
        val body = target.frame.toRect()
        val extra = (target.bubble.gap + target.bubble.diameter).coerceAtLeast(0f)
        return if (layout.bubbleSide > 0f) body.copy(right = body.right + extra)
        else body.copy(left = body.left - extra)
    }

    private fun boundsOf(target: Target) = SceneBounds(drawnRect(target), touchRects(target))

    // endregion

    // region Moving

    private fun moveTo(next: Target, release: Release? = null) {
        val previous = target
        if (next == previous && release == null && !snapNext) return
        target = next
        if (springs.reduced) return launchMotion { swap(previous, next) }

        moveHeroes(next)
        if (snapNext) {
            snapNext = false
            launchMotion { appear(previous, next) }
            return
        }
        launchMotion {
            host.reserve(motionBounds(next))
            morphTo(next, release)
        }
    }

    private suspend fun morphTo(next: Target, release: Release? = null) {
        // A further card stays solid until it is out of sight under the first one. Faded, it would look like a ghost.
        val slipsAway = role == Role.CARD && !next.present
        coroutineScope {
            launch {
                size.animateTo(
                    next.frame.bodySize(),
                    springs.morph(BodySize.Threshold),
                    initialVelocity = release?.size ?: size.velocity,
                )
            }
            launch {
                place.animateTo(
                    next.frame.place(),
                    springs.morph(Offset(0.4f, 0.4f)),
                    initialVelocity = release?.place ?: place.velocity,
                )
            }
            launch { bubble.animateTo(next.bubble, springs.quick(BubbleShape.Threshold)) }
            if (!slipsAway) launch { animatePresence(next.present) }
        }
        // Overtaken by another motion, this one ends early. Then it is not the one to say when.
        if (slipsAway && target == next) presence.snapTo(0f)
    }

    /** Runs [motion]. When the last of several overlapping ones ends, the host gets its spare room back. */
    private fun launchMotion(motion: suspend () -> Unit) {
        scope.launch {
            motions++
            try {
                motion()
            } finally {
                motions--
            }
            if (motions == 0 && drag == null) {
                target?.let { host.settle(boundsOf(it)) }
                onRest()
            }
        }
    }

    /** First placement, or a new display: be in position first, then appear. */
    private suspend fun appear(previous: Target?, next: Target) {
        val source = above?.frame
        if (source != null && next.present) {
            // A further card starts out exactly under the one it hangs below, where nobody sees it.
            size.snapTo(source.bodySize())
            place.snapTo(source.place())
            bubble.snapTo(next.bubble)
            presence.snapTo(1f)
            host.reserve(motionBounds(next))
            return morphTo(next)
        }
        size.snapTo(next.frame.bodySize())
        place.snapTo(next.frame.place())
        bubble.snapTo(next.bubble)
        host.reserve(boundsOf(next))
        if (previous?.present == true && next.present) presence.snapTo(1f) else animatePresence(next.present)
    }

    private suspend fun animatePresence(present: Boolean) {
        val goal = if (present) 1f else 0f
        if (presence.value == goal && !presence.isRunning) return
        presence.animateTo(goal, if (present) springs.morph(0.002f) else springs.fade())
    }

    /**
     * Reduced motion: nothing travels. Content fades out, everything changes places while the island
     * is empty, and the new content fades in. Meanwhile the old shape fades into the new one. What
     * they have in common stays black, so the camera is covered all along.
     *
     * If only the size changes, say for another digit, a fade would be more restless than none.
     */
    private suspend fun swap(previous: Target?, next: Target) {
        if (isClearing) return
        val jumps = snapNext
        // Another display: be in position first, the old one means nothing there.
        if (jumps) arrange(next)
        val fades = !jumps && next.present && presence.value > 0f && previous?.picture != next.picture

        isClearing = true
        val goal = try {
            if (fades) veil.animateTo(0f, springs.fadeOut())
            if (!next.present) presence.animateTo(0f, springs.fadeOut())
            reserveForTarget()
        } finally {
            isClearing = false
        }
        if (drag !is Drag.Morph) {
            if (fades) {
                buildSilhouette(outline, originX = 0f)
                blend.snapTo(0f)
            }
            arrange(goal)
        }
        coroutineScope {
            launch { blend.animateTo(1f, springs.fade()) }
            launch { veil.animateTo(1f, springs.fade()) }
            if (goal.present) launch { presence.animateTo(1f, springs.fade()) }
        }
    }

    /** Waits for enough space. The target may change meanwhile, and only the newest one counts. */
    private suspend fun reserveForTarget(): Target {
        while (true) {
            val goal = checkNotNull(target)
            if (goal.present) host.reserve(motionBounds(goal))
            if (goal == target) return goal
        }
    }

    /** Puts everything where it belongs and drops what is no longer shown. */
    private suspend fun arrange(goal: Target) {
        snapNext = false
        size.snapTo(goal.frame.bodySize())
        place.snapTo(goal.frame.place())
        bubble.snapTo(goal.bubble)
        slots.removeAll { !it.active }
        slots.forEach { it.reveal.snapTo(1f) }
        heroes.removeAll { !it.active }
        for ((activity, carrier) in wantedHeroes()) {
            val hero = heroes.firstOrNull { it.id == activity.id } ?: continue
            val box = heroBox(carrier, goal) ?: continue
            hero.placed = true
            hero.dimmed = false
            hero.carrier = carrier
            hero.box.snapTo(box)
            hero.reveal.snapTo(1f)
        }
    }

    /** The space needed to get from where the island is now to [next], overshoot included. */
    private fun motionBounds(next: Target, slack: Float = 28f): SceneBounds {
        val from = frame.toRect()
        val fromBubble = bubbleFrame?.toRect() ?: from
        val to = if (next.present) drawnRect(next) else from
        val travel = maxOf(abs(to.width - from.width), abs(to.height - from.height))
        val margin = maxOf(dp(slack), travel * 0.22f)
        val union = Rect(
            left = minOf(from.left, fromBubble.left, to.left) - margin,
            top = 0f,
            right = maxOf(from.right, fromBubble.right, to.right) + margin,
            bottom = maxOf(from.bottom, to.bottom) + margin,
        )
        return SceneBounds(union, touchRects(next))
    }

    // endregion

    // region Heroes

    private fun syncHeroes() {
        val wanted = wantedHeroes()
        heroes.forEach { hero -> hero.active = wanted.any { it.first.id == hero.id } }
        for ((activity, carrier) in wanted) {
            val hero = heroes.firstOrNull { it.id == activity.id }
            if (hero == null) heroes += Hero(activity.id, activity, carrier) else hero.activity = activity
        }
        if (!springs.reduced) target?.let(::moveHeroes)
    }

    /** After a drag: brings back artwork that is needed after all. */
    private fun undim() {
        if (springs.reduced) return
        for (hero in heroes) {
            if (!hero.dimmed) continue
            hero.dimmed = false
            if (hero.active) scope.launch { hero.reveal.animateTo(1f, springs.fade()) }
        }
    }

    private fun wantedHeroes(): List<Pair<LiveActivity, Hero.Carrier>> = buildList {
        val current = state
        current.mainActivity?.let { add(it to Hero.Carrier.BODY) }
        if (current is IslandState.Split) add(current.bubble to Hero.Carrier.BUBBLE)
    }

    private fun moveHeroes(next: Target) {
        for ((activity, carrier) in wantedHeroes()) {
            val hero = heroes.firstOrNull { it.id == activity.id } ?: continue
            val goal = heroBox(carrier, next) ?: continue
            if (!hero.placed || snapNext) {
                hero.placed = true
                hero.carrier = carrier
                immediately { hero.box.snapTo(goal) }
                continue
            }
            val start =
                if (hero.carrier == carrier) hero.box.value
                else hero.box.value.rebased(origin(hero.carrier), origin(carrier))
            val changedCarrier = hero.carrier != carrier
            hero.carrier = carrier
            if (!changedCarrier && hero.box.targetValue == goal) continue
            // Undispatched, so that the new carrier and the rebased position land in the same frame.
            immediately {
                val velocity = hero.box.velocity
                if (changedCarrier) hero.box.snapTo(start)
                hero.box.animateTo(goal, springs.morph(HeroBox.Threshold), velocity)
            }
        }
    }

    /**
     * The point a hero's position is measured from, as drawn right now.
     *
     * For the bubble this is the corner of a box of its final size around its centre. It exists from the
     * moment the bubble starts to leave the pill, so artwork moving over to it never jumps.
     */
    fun origin(carrier: Hero.Carrier): Offset {
        val place = bubblePlace.takeIf { carrier == Hero.Carrier.BUBBLE } ?: return Offset(frame.left, frame.top)
        val half = (layout?.bubbleDiameter ?: place.width) / 2f
        return Offset(place.centerX - half, place.centerY - half)
    }

    fun carrierOf(hero: Hero): Hero.Carrier = hero.carrier

    private fun HeroBox.rebased(from: Offset, to: Offset) =
        copy(x = x + from.x - to.x, y = y + from.y - to.y)

    private fun heroBox(carrier: Hero.Carrier, next: Target): HeroBox? {
        val layout = layout ?: return null
        if (carrier == Hero.Carrier.BUBBLE) {
            val diameter = layout.bubbleDiameter
            return HeroBox(diameter / 2f, diameter / 2f, diameter - dp(9f))
        }
        return when (val key = state.slotKey()) {
            is SlotKey.Sides -> sidesHeroBox(layout, next.frame)
            is SlotKey.ActivityCard -> cardHeroBox(layout, slots.firstOrNull { it.key == key }, key)
            SlotKey.QuickActions, null -> null
        }
    }

    private fun sidesHeroBox(layout: IslandLayout, frame: Frame): HeroBox {
        val side = with(density) { IslandDimens.SidesHero.toPx() }
        return HeroBox(layout.leadOffset() + side / 2f, frame.height / 2f, side)
    }

    private fun cardHeroBox(layout: IslandLayout, slot: Slot?, key: SlotKey.ActivityCard): HeroBox {
        val banner = key.banner
        val padding = with(density) { IslandDimens.CardPadding.toPx() }
        val side = if (banner) dp(BANNER_HERO_DP) else with(density) { IslandDimens.CardHero.toPx() }
        val top = slot?.heroTop?.takeUnless { it.isNaN() } ?: heroTop(layout, key)
        return HeroBox(padding + side / 2f, top + side / 2f, side)
    }

    /** An estimate until the card has been measured. See [HeaderPlacement]. */
    private fun heroTop(layout: IslandLayout, key: SlotKey.ActivityCard): Float {
        val padding = dp(if (key.banner) 14f else 18f)
        if (isHanging(key)) return padding
        val side = layout.anchor.camera.side
        return if (side == CameraSide.START || side == CameraSide.END) maxOf(padding, layout.cameraBand) else padding
    }

    // endregion

    // region Press and drag

    private sealed interface Drag {
        /** Opening or closing under the finger. */
        class Morph(
            val from: Frame,
            val estimate: Frame,
            val expanding: Boolean,
            val leaving: Slot?,
            val arriving: Slot?,
            val hero: Hero?,
            val heroFrom: HeroBox?,
            /** Artwork that does not come along, such as the one in the bubble. */
            val others: List<Hero>,
            var progress: Float = 0f,
        ) : Drag

        /** Tugging sideways or against something that does not open. */
        class Tug(val limitX: Float, val limitY: Float) : Drag
    }

    private class Release(val size: BodySize, val place: Offset)

    fun press(down: Boolean) {
        scope.launch {
            press.animateTo(if (down) 1f else 0f, springs.quick(0.004f))
        }
    }

    /** The finger starts pulling the pill open. [activity] is what the card will show. */
    fun beginExpand(activity: LiveActivity) {
        val layout = layout ?: return
        val key = SlotKey.ActivityCard(activity.id)
        val arriving = slots.firstOrNull { it.key == key } ?: Slot(key, activity).also { slots += it }
        arriving.scrubbed = true
        val leaving = slots.lastOrNull { it.active && it !== arriving }?.also { it.scrubbed = true }
        val hero = heroes.firstOrNull { it.id == activity.id }
        startMorph(layout.card(dp(TYPICAL_CARD_DP), cardTop(layout, key)), expanding = true, leaving, arriving, hero)
    }

    /** The finger starts pushing the card closed. [resting] is what will be left. */
    fun beginCollapse(resting: IslandState) {
        val layout = layout ?: return
        val side = with(density) { IslandDimens.SidesHero.toPx() }
        val estimate =
            if (resting is IslandState.Idle) layout.idle else layout.sides(side, dp(TYPICAL_TRAIL_DP))
        val leaving = slots.lastOrNull { it.active }?.also { it.scrubbed = true }
        val hero = heroes.firstOrNull { it.id == resting.mainActivity?.id && it.id == state.mainActivity?.id }
        startMorph(estimate, expanding = false, leaving, arriving = null, hero)
    }

    private fun startMorph(
        estimate: Frame,
        expanding: Boolean,
        leaving: Slot?,
        arriving: Slot?,
        hero: Hero?,
    ) {
        val body = size.value
        val origin = place.value
        val from = Frame(origin.x, origin.y, body.width, body.height, body.corner)
        val others = heroes.filter { it.active && it !== hero }
        drag = Drag.Morph(from, estimate, expanding, leaving, arriving, hero, hero?.box?.value, others)
        val current = target ?: return
        scope.launch {
            val grown = SceneBounds(
                drawn = motionBounds(current.copy(frame = estimate)).drawn.let {
                    // A card taller than the estimate must not be cut off mid-drag.
                    if (expanding) it.copy(bottom = it.bottom + dp(140f)) else it
                },
                touch = touchRects(current),
            )
            host.reserve(grown)
        }
    }

    /** The finger tugs at the island without opening or closing it. */
    fun beginTug(firm: Boolean) {
        val reach = if (firm) dp(14f) else dp(46f)
        drag = Drag.Tug(limitX = reach, limitY = if (firm) dp(10f) else dp(30f))
        target?.let { current -> scope.launch { host.reserve(motionBounds(current, slack = 48f)) } }
    }

    /** Moves the current drag to [dx], [dy], measured from where it began. */
    fun dragTo(dx: Float, dy: Float) {
        when (val current = drag) {
            is Drag.Morph -> scrub(current, dy)
            is Drag.Tug -> immediately {
                pull.snapTo(Offset(rubberBand(dx, current.limitX), rubberBand(dy, current.limitY)))
            }
            null -> Unit
        }
    }

    private fun scrub(morph: Drag.Morph, dy: Float) {
        val to = morph.destination()
        val travel = to.bottom - morph.from.bottom
        if (abs(travel) < 1f) return
        val raw = dy / travel
        val slack = dp(44f)
        val progress = when {
            raw < 0f -> -rubberBand(-raw * abs(travel), slack) / abs(travel)
            raw > 1f -> 1f + rubberBand((raw - 1f) * abs(travel), slack) / abs(travel)
            else -> raw
        }
        morph.progress = progress

        val inside = progress.coerceIn(0f, 1f)
        // Height follows the finger exactly. Width gets there sooner, which reads as opening up.
        val widen = 1f - (1f - inside) * (1f - inside)
        val overshoot = progress - inside
        val next = BodySize(
            width = lerp(morph.from.width, to.width, widen) * (1f - 0.12f * abs(overshoot)),
            height = lerp(morph.from.height, to.height, progress).coerceAtLeast(1f),
            corner = lerp(morph.from.corner, to.corner, inside),
        )
        val origin = Offset(
            lerp(morph.from.centerX, to.centerX, widen),
            lerp(morph.from.top, to.top, inside),
        )
        val layout = layout
        val swallowed = layout?.let(::mergedBubble)
        immediately {
            size.snapTo(next)
            place.snapTo(origin)
            if (morph.expanding && swallowed != null && inside > 0.06f && bubble.targetValue != swallowed) {
                scope.launch { bubble.animateTo(swallowed, springs.quick(BubbleShape.Threshold)) }
                for (hero in morph.others) {
                    hero.dimmed = true
                    scope.launch { hero.reveal.animateTo(0f, springs.fadeOut()) }
                }
            }
            val fading =
                if (morph.expanding) 1f - smoothstep(0f, 0.32f, inside) else 1f - smoothstep(0.1f, 0.85f, inside)
            morph.leaving?.reveal?.snapTo(fading)
            morph.arriving?.reveal?.snapTo(smoothstep(0.3f, 0.95f, inside))
            if (!morph.expanding) {
                for (hero in morph.others) {
                    hero.dimmed = true
                    hero.reveal.snapTo(fading)
                }
            }
            val heroFrom = morph.heroFrom
            if (morph.hero != null && heroFrom != null && layout != null) {
                val heroTo =
                    if (morph.expanding) cardHeroBox(layout, morph.arriving, SlotKey.ActivityCard(morph.hero.id))
                    else sidesHeroBox(layout, to)
                morph.hero.box.snapTo(
                    HeroBox(
                        lerp(heroFrom.x, heroTo.x, inside),
                        lerp(heroFrom.y, heroTo.y, inside),
                        lerp(heroFrom.size, heroTo.size, inside),
                    ),
                )
            }
        }
    }

    private fun Drag.Morph.destination(): Frame {
        val layout = layout ?: return estimate
        return arriving?.let { it.frameIn(layout, cardTop(layout, it.key)) } ?: estimate
    }

    /** Whether letting go now, at this speed, completes the gesture. */
    fun wouldCommit(dx: Float, dy: Float, velocityX: Float, velocityY: Float): Boolean {
        val fling = dp(480f)
        return when (val current = drag) {
            is Drag.Morph -> {
                val towards = if (current.destination().bottom > current.from.bottom) velocityY else -velocityY
                when {
                    towards > fling -> true
                    towards < -fling -> false
                    else -> current.progress > 0.34f
                }
            }
            is Drag.Tug -> {
                val horizontal = abs(dx) > abs(dy)
                val distance = if (horizontal) dx else dy
                val speed = if (horizontal) velocityX else velocityY
                val sameWay = distance * speed >= 0f
                // Between the pill and the screen edge there is hardly any room to swipe up.
                val upwards = !horizontal && distance < 0f
                val far = dp(if (upwards) 11f else 30f)
                abs(distance) > far && sameWay || abs(speed) > (if (upwards) fling / 2f else fling) && sameWay
            }
            null -> false
        }
    }

    /** The finger let go. Whatever speed it had carries on into the springs. */
    fun endDrag(velocityX: Float, velocityY: Float, committed: Boolean) {
        val current = drag ?: return
        drag = null
        when (current) {
            is Drag.Morph -> endMorph(current, velocityY, committed)
            is Drag.Tug -> {
                val limit = dp(2_400f)
                launchMotion {
                    pull.animateTo(
                        Offset.Zero,
                        springs.quick(Offset(0.4f, 0.4f)),
                        initialVelocity = Offset(
                            (velocityX * 0.35f).coerceIn(-limit, limit),
                            (velocityY * 0.35f).coerceIn(-limit, limit),
                        ),
                    )
                }
            }
        }
    }

    private fun endMorph(morph: Drag.Morph, velocityY: Float, committed: Boolean) {
        val layout = layout ?: return
        val to = morph.destination()
        val travel = to.bottom - morph.from.bottom
        val speed = velocityY.coerceIn(-dp(5_000f), dp(5_000f))
        val rate = if (abs(travel) < 1f) 0f else speed / travel
        val release = Release(
            size = BodySize((to.width - morph.from.width) * rate, speed, (to.corner - morph.from.corner) * rate),
            place = Offset((to.centerX - morph.from.centerX) * rate, 0f),
        )
        if (!committed) {
            morph.leaving?.scrubbed = false
            morph.arriving?.let { if (!it.active) it.scrubbed = false }
            undim()
            target = null
            computeTarget()?.let { moveTo(it, release) }
            return
        }
        // Head for the destination right away. The state change that follows only fine-tunes it.
        val shape = if (morph.expanding) mergedBubble(layout) else bubble.targetValue
        moveTo(Target(to, shape, present = true, heroTop = morph.arriving?.heroTop?.takeUnless { it.isNaN() }), release)
        val before = state
        scope.launch {
            repeat(COMMIT_GRACE_FRAMES) { withFrameNanos { } }
            // The state machine had other ideas, for instance because the activity just ended.
            if (state == before && drag == null) {
                slots.forEach { it.scrubbed = false }
                undim()
                target = null
                computeTarget()?.let { moveTo(it) }
            }
        }
    }

    /** The gesture was taken away, for example because the window lost touch. */
    fun cancelDrag() = endDrag(0f, 0f, committed = false)

    val isDragging: Boolean get() = drag != null

    fun describe(): String =
        "${state::class.simpleName}, frame=$frame, presence=${presence.value}, slots=${slots.size}, " +
            "heroes=${heroes.size}, target=${target?.frame}, camera=${layout?.anchor?.camera}"

    // endregion

    /** Applies finger movement in the same frame instead of queueing it. */
    private fun immediately(block: suspend CoroutineScope.() -> Unit) {
        scope.launch(start = CoroutineStart.UNDISPATCHED, block = block)
    }

    private fun dp(value: Float): Float = with(density) { value.dp.toPx() }

    companion object {
        const val BANNER_HERO_DP = 42f

        /** How far each edge of a stack comes out, and by how much it is narrower on either side. */
        private const val STACK_RIM_DP = 4.5f
        private const val STACK_INSET_DP = 5f

        /** How long content waits so that the container is seen to move first. */
        const val CONTENT_LAG_MS = 55L

        private const val COMMIT_GRACE_FRAMES = 4
        private const val TYPICAL_CARD_DP = 168f
        private const val TYPICAL_TRAIL_DP = 46f
    }
}

/** Which content belongs to a state. Null when only the empty pill is showing. */
internal fun IslandState.slotKey(): SlotKey? = when (this) {
    IslandState.Hidden, IslandState.Idle -> null
    is IslandState.Compact -> SlotKey.Sides(main.id)
    is IslandState.Split -> SlotKey.Sides(main.id)
    is IslandState.Peek ->
        if (alert.content is ActivityContent.System) SlotKey.Sides(alert.id, wide = true)
        else SlotKey.ActivityCard(alert.id, banner = true)
    is IslandState.Expanded -> when (val shown = card) {
        is Card.Activity -> SlotKey.ActivityCard(shown.activity.id)
        Card.QuickActions -> SlotKey.QuickActions
    }
}
