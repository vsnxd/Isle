package app.isle.overlay

import android.accessibilityservice.AccessibilityService
import android.content.ComponentCallbacks
import android.content.Context
import android.content.res.Configuration
import android.database.ContentObserver
import android.graphics.PointF
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.ContextThemeWrapper
import android.view.Display
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.WindowManager
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.AndroidUiDispatcher
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import app.isle.IsleGraph
import app.isle.R
import app.isle.core.IslandEvent
import app.isle.core.IslandState
import app.isle.core.LiveActivity
import app.isle.core.mainActivity
import app.isle.design.IslandSprings
import app.isle.design.IslandTheme
import app.isle.design.scheme
import app.isle.gestures.ActionRunner
import app.isle.gestures.IslandGestures
import app.isle.gestures.IslandTouchLayout
import app.isle.gestures.ShadeHandover
import app.isle.overlay.content.IslandEnvironment
import app.isle.overlay.content.LocalIslandEnvironment
import app.isle.overlay.content.shown
import app.isle.overlay.scene.IslandLayout
import app.isle.overlay.scene.IslandStage
import app.isle.overlay.scene.StagePicture
import app.isle.overlay.scene.StageScene
import app.isle.overlay.scene.picture
import app.isle.scroll.ScrollToTop
import app.isle.scroll.StatusBarStrip
import app.isle.settings.IsleSettings
import app.isle.settings.Placement
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.io.PrintWriter

/**
 * Everything on screen that belongs to Isle, from the moment the service connects until it goes away.
 *
 * Holds no state worth saving. If the process dies, the next instance builds the same picture from
 * the settings file and from what the sources report.
 */
internal class IslandOverlay(
    private val service: AccessibilityService,
    private val graph: IsleGraph,
    /** The display changed in a way that needs new windows, such as another density. */
    private val onRebuild: () -> Unit,
) {
    private val scope = CoroutineScope(SupervisorJob() + AndroidUiDispatcher.Main)
    private val display: Display =
        service.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)
    private val windowContext = windowContext()
    private val context: Context = ContextThemeWrapper(windowContext, R.style.Theme_Isle)

    /** The service's own, because the one of a window context lacks the right to add overlays on Android 12. */
    private val windowManager = service.getSystemService(WindowManager::class.java)
    private val density = context.resources.displayMetrics.density
    private val scale = readDisplayFacts(context, display).scale

    private val owners = OverlayOwners()
    private val haptics = Haptics(context)
    private val watcher = ScreenWatcher(service, scope)
    private val scrolling = ScrollToTop(service)
    private val handover = ShadeHandover(service, watcher::isShadeShowing, ::barePoint)
    private var scrollJob: Job? = null
    private var lastScroll: ScrollToTop.Outcome? = null
    private var facts: DisplayFacts? = null
    private var settings = IsleSettings()
    private var animationsOff by mutableStateOf(false)
    private var started = false

    /** Start of the touch that closed a card by landing next to it. It must not do anything else. */
    private var spentTouch = -1L

    private val actions = ActionRunner(
        service, scope, graph.store, graph.hub, graph.toggles, haptics, scrollToTop = { scrollToTop(null) },
    )
    private val root: IslandTouchLayout
    private val window: IslandWindow
    private val scene: IslandStage
    private val gestures: IslandGestures
    private val strip = StatusBarStrip(context, windowManager, handover, StripCallbacks())

    init {
        lateinit var gestures: IslandGestures
        root = IslandTouchLayout(context) { gestures }
        window = IslandWindow(context, windowManager, display, root, owners, density)
        scene = IslandStage(scope, window, Density(scale.unit), springsFor(settings))
        gestures = IslandGestures(scene, graph.store, { settings.gestures }, actions, haptics, handover, density)
        this.gestures = gestures
    }

    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) = Unit
        override fun onDisplayRemoved(displayId: Int) = Unit
        override fun onDisplayChanged(displayId: Int) {
            if (displayId == Display.DEFAULT_DISPLAY) refreshDisplay()
        }
    }

    /** A window context learns of a rotation separately, and only then reports the new size. */
    private val sizeListener = object : ComponentCallbacks {
        override fun onConfigurationChanged(newConfig: Configuration) = refreshDisplay()

        @Suppress("OVERRIDE_DEPRECATION")
        override fun onLowMemory() = Unit
    }

    private val animationObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) = readAnimationScale()
    }

    fun start() {
        // Below the island, so that the pill keeps its own touches.
        strip.add()
        root.show { OverlayContent() }
        // A screen reader looks for the island where it can be touched.
        window.pad?.show { SpokenIsland(fillsWindow = true) }
        root.isOnIsland = window::isOnIsland
        root.onTouchOutside = ::onTouchOutside
        root.isEcho = handover::isTakingBack
        root.onBack = {
            val used = graph.store.model.value.state is IslandState.Expanded
            graph.store.dispatch(IslandEvent.Collapse)
            used
        }
        window.onBack = { graph.store.dispatch(IslandEvent.Collapse) }
        window.add()
        graph.events.clocks.stage = root

        service.getSystemService(DisplayManager::class.java)
            .registerDisplayListener(displayListener, Handler(Looper.getMainLooper()))
        windowContext.registerComponentCallbacks(sizeListener)
        service.contentResolver.registerContentObserver(
            Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE), false, animationObserver,
        )
        readAnimationScale()
        watcher.onSettled = {
            refreshDisplay()
            window.checkReaders()
        }
        watcher.start()

        scope.launch { graph.settings.settings.filterNotNull().collect(::apply) }
        scope.launch {
            graph.store.model.map { it.picture }.distinctUntilChanged().collect(::show)
        }
        scope.launch { graph.store.cues.collect(haptics::play) }
        scope.launch {
            combine(watcher.screen, graph.settings.settings.filterNotNull()) { screen, settings -> screen to settings }
                .collect { (screen, settings) -> react(screen, settings) }
        }
    }

    fun stop() {
        scope.cancel()
        watcher.stop()
        service.getSystemService(DisplayManager::class.java).unregisterDisplayListener(displayListener)
        windowContext.unregisterComponentCallbacks(sizeListener)
        service.contentResolver.unregisterContentObserver(animationObserver)
        owners.destroy()
        if (graph.events.clocks.stage === root) graph.events.clocks.stage = null
        window.remove()
        strip.remove()
    }

    fun onWindowsChanged() = watcher.onWindowsChanged()

    fun onConfigurationChanged() {
        root.post(::refreshDisplay)
    }

    fun dump(writer: PrintWriter) {
        val model = graph.store.model.value
        writer.println("Isle")
        writer.println("  state: ${model.state::class.simpleName}, blockers: ${model.blockers}")
        writer.println(
            "  open: ${model.state.mainActivity.kind()} + ${model.fan.map { it.kind() }}, pill: " +
                "${model.pill::class.simpleName} ${model.pill.mainActivity.kind()}",
        )
        writer.println("  queue: ${model.queue.items.map { it.content::class.simpleName }}, waiting: ${model.waiting.size}")
        writer.println("  screen: ${watcher.screen.value}")
        writer.println("  display: $facts")
        writer.println("  scene: ${scene.describe()}")
        writer.println("  window: ${window.describe()}")
        writer.println("  strip: ${strip.describe()}")
        writer.println("  last scroll: $lastScroll, flicks: ${scrolling.flicks}")
    }

    /** What sort of activity it is. Never what it says. */
    private fun LiveActivity?.kind(): String? = this?.content?.let { it::class.simpleName }?.substringAfter('$')

    // region Reacting

    private fun apply(next: IsleSettings) {
        settings = next
        haptics.enabled = next.motion.haptics
        scene.springs = springsFor(next)
        started = true
        refreshDisplay(force = true)
        graph.hub.reconsider()
    }

    private fun show(picture: StagePicture) {
        val state = picture.state
        // Content can only be measured in a visible window, and the scene only moves once it has been.
        if (state !is IslandState.Hidden && (state !is IslandState.Idle || scene.layout?.anchor?.showIdle == true)) {
            window.wake()
        }
        val isOpen = state is IslandState.Expanded
        if (!isOpen) window.setTyping(false)
        window.isOpen = isOpen
        scene.show(picture)
    }

    private fun react(screen: Screen, settings: IsleSettings) {
        graph.store.dispatch(IslandEvent.Foreground(screen.foreground))
        graph.store.dispatch(IslandEvent.Blocked(blockersFor(screen, settings)))
        configureStrip(screen, settings)
        window.checkReaders()
    }

    private fun configureStrip(screen: Screen, settings: IsleSettings) {
        val display = facts ?: return
        val height = settings.scroll.stripHeight?.let { (it * density).toInt() } ?: display.statusBarHeight
        strip.configure(display.width, height.coerceAtLeast(1), active = stripActive(screen, settings))
    }

    /**
     * The strip leaves the edges of the status bar free. The island may cover one of them, but not both.
     * Android rounds the positions of gestures, so this has to be a whole pixel.
     */
    private fun barePoint(): PointF {
        val display = facts ?: return PointF()
        val islandOnLeft = scene.layout?.anchor.let { it != null && it.centerX < display.width / 2f }
        return PointF(if (islandOnLeft) display.width - 1f else 0f, (display.statusBarHeight / 2).toFloat())
    }

    private fun refreshDisplay() = refreshDisplay(force = false)

    /**
     * Called for every sign that the display may have changed. No single one is reliable: each part of
     * Android learns of a rotation or a new display size in its own time, and the status bar comes last.
     */
    private fun refreshDisplay(force: Boolean) {
        if (!started) return
        val next = readDisplayFacts(context, display)
        if (next.density != density || next.scale != scale) {
            // More than one signal can bring the same news. The next instance takes it from here.
            started = false
            return onRebuild()
        }
        if (next == facts && !force) return
        facts = next
        watcher.onDisplay(next)
        val anchor = AnchorResolver.resolve(next, settings.placements[next.signature] ?: Placement(), settings.look.outline)
        window.moveTo(anchor)
        val layout = IslandLayout(anchor, Density(scale.unit), scale.minTouch)
        scene.placeOn(layout)
        graph.store.dispatch(settings.activities.configurationFor(layout))
        show(graph.store.model.value.picture)
        configureStrip(watcher.screen.value, settings)
    }

    private fun readAnimationScale() {
        val scale = Settings.Global.getFloat(service.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        animationsOff = scale == 0f
        scene.springs = springsFor(settings)
    }

    private fun springsFor(settings: IsleSettings) =
        IslandSprings(settings.motion.preset.scheme(), reduced = settings.motion.reduce || animationsOff)

    private fun onTouchOutside(downTime: Long) {
        cancelScroll()
        if (graph.store.model.value.state is IslandState.Expanded) spentTouch = downTime
        graph.store.dispatch(IslandEvent.TouchedOutside)
    }

    // endregion

    // region Scroll to top

    private inner class StripCallbacks : StatusBarStrip.Callbacks {
        override fun onStripTapped(x: Int, downTime: Long) {
            if (downTime != spentTouch) scrollToTop(x)
        }

        override fun onPullDown(fromRightSide: Boolean) {
            haptics.tick()
            service.performGlobalAction(
                if (fromRightSide) AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS
                else AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS,
            )
        }

        override fun onTouchElsewhere() = cancelScroll()
    }

    private fun scrollToTop(tapX: Int?) {
        scrollJob?.cancel()
        scrollJob = scope.launch {
            val outcome = scrolling.run(tapX) {
                haptics.confirm()
                scene.main.blip()
            }
            lastScroll = outcome
            if (outcome == ScrollToTop.Outcome.NOTHING_TO_SCROLL) scene.main.shake()
        }
    }

    /** A finger on the screen always wins, unless it is the flick this app is making itself. */
    private fun cancelScroll() {
        if (!scrolling.isFlicking) scrollJob?.cancel()
    }

    // endregion

    // region Content

    private fun ViewGroup.show(content: @Composable () -> Unit) {
        owners.attachTo(this)
        addView(ComposeView(context).also { it.setContent(content) }, MATCH_PARENT, MATCH_PARENT)
    }

    @Composable
    private fun SpokenIsland(fillsWindow: Boolean) {
        val screen by watcher.screen.collectAsState()
        val model by graph.store.model.collectAsState()
        val stored by graph.settings.settings.collectAsState()
        PillSemantics(scene.pill, hideMessages = screen.isLocked) { graph.store.dispatch(IslandEvent.Expand(it)) }
        IslandSemantics(
            scene.main, fillsWindow,
            hideMessages = screen.isLocked,
            canBringBack = model.dismissedLast != null,
            gestures = (stored ?: settings).gestures,
            onAction = actions::run,
        )
    }

    @Composable
    private fun OverlayContent() {
        val stored by graph.settings.settings.collectAsState()
        val settings = stored ?: return
        val screen by watcher.screen.collectAsState()
        IslandTheme(settings.motion.preset) {
            val dynamicAccent = MaterialTheme.colorScheme.primary
            val reduced = settings.motion.reduce || animationsOff
            val environment = remember(settings.look, dynamicAccent, reduced, screen.isLocked) {
                IslandEnvironment(
                    art = graph.art,
                    toggles = graph.toggles,
                    accentMode = settings.look.accent,
                    dynamicAccent = dynamicAccent,
                    keyline = settings.look.keyline,
                    outline = settings.look.outline.shown(dynamicAccent),
                    reducedMotion = reduced,
                    minTouch = (scale.minTouch / scale.unit).dp,
                    hideMessages = screen.isLocked,
                    perform = graph.hub::perform,
                    run = { actions.run(it) },
                    collapse = { graph.store.dispatch(IslandEvent.Collapse) },
                    onTyping = window::setTyping,
                    tick = haptics::tick,
                    claimSideways = { gestures.sidewaysClaimed = true },
                )
            }
            CompositionLocalProvider(
                LocalIslandEnvironment provides environment,
                LocalDensity provides Density(scale.unit, LocalDensity.current.fontScale),
            ) {
                StageScene(scene)
                if (window.pad == null) SpokenIsland(fillsWindow = false)
            }
        }
    }

    // endregion

    private fun windowContext(): Context =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            service.createWindowContext(display, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, null)
        } else {
            service
        }
}
