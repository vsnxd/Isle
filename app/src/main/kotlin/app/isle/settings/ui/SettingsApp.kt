package app.isle.settings.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.IntOffset
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.ui.NavDisplay
import app.isle.IsleGraph
import app.isle.design.IsleTheme
import app.isle.onboarding.Access
import app.isle.onboarding.Onboarding
import app.isle.onboarding.rememberAccess
import app.isle.settings.IsleSettings
import kotlinx.serialization.Serializable

@Serializable data object HomePage : NavKey
@Serializable data object LookPage : NavKey
@Serializable data object MotionPage : NavKey
@Serializable data object GesturesPage : NavKey
@Serializable data object ScrollPage : NavKey
@Serializable data object ActivitiesPage : NavKey
@Serializable data object AppsPage : NavKey
@Serializable data object PopupsPage : NavKey
@Serializable data object LiveUpdatesPage : NavKey
@Serializable data object VisibilityPage : NavKey
@Serializable data object DemoPage : NavKey
@Serializable data object AccessPage : NavKey
@Serializable data object PrivacyPage : NavKey

/** Everything behind the launcher icon: the introduction, and from then on the settings. */
@Composable
fun SettingsApp(graph: IsleGraph) {
    val stored by graph.settings.settings.collectAsStateWithLifecycle()
    val settings = stored
    // One answer for every page, so that none of them has to wait and find out again.
    val access = rememberAccess(graph)
    IsleTheme(settings?.motion?.preset ?: IsleSettings().motion.preset) {
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainer)) {
            // Nothing until the file has been read, or the introduction would flash up every time.
            if (settings != null) {
                AnimatedContent(
                    targetState = settings.onboarded,
                    transitionSpec = { (fadeIn() + scaleIn(initialScale = 0.94f)) togetherWith fadeOut() },
                    label = "start",
                ) { onboarded ->
                    if (onboarded) Pages(graph, access, settings) else Onboarding(graph, access, settings)
                }
            }
        }
    }
}

@Composable
private fun Pages(graph: IsleGraph, access: Access, settings: IsleSettings) {
    val stack = rememberNavBackStack(HomePage)
    val update: ((IsleSettings) -> IsleSettings) -> Unit = graph.settings::update
    fun back() {
        if (stack.size > 1) stack.removeLastOrNull()
    }
    fun open(page: NavKey) {
        if (stack.lastOrNull() != page) stack.add(page)
    }
    NavDisplay(
        backStack = stack,
        onBack = { back() },
        transitionSpec = { slide(forward = true) },
        popTransitionSpec = { slide(forward = false) },
        predictivePopTransitionSpec = { slide(forward = false) },
        entryProvider = entryProvider {
            entry<HomePage> { HomeScreen(graph, access, settings, update, ::open) }
            entry<LookPage> { LookScreen(settings, update, ::back) }
            entry<MotionPage> { MotionScreen(settings, update, ::back) }
            entry<GesturesPage> { GesturesScreen(settings, update, ::back) }
            entry<ScrollPage> { ScrollScreen(settings, update, ::back) { open(AppsPage) } }
            entry<ActivitiesPage> { ActivitiesScreen(settings, update, ::back) }
            entry<AppsPage> { AppRulesScreen(settings, update, ::back) }
            entry<PopupsPage> { PopupsScreen(graph, access, settings, update, ::back) }
            entry<LiveUpdatesPage> { LiveUpdatesScreen(access, ::back) }
            entry<VisibilityPage> { VisibilityScreen(settings, update, ::back) { open(AppsPage) } }
            entry<DemoPage> { DemoScreen(graph, settings, ::back) }
            entry<AccessPage> { AccessScreen(graph, access, settings, update, ::back) }
            entry<PrivacyPage> { PrivacyScreen(::back) }
        },
    )
}

/**
 * Pages slide past each other. The springs are firmer than those of the theme on purpose: the page
 * that leaves stays on top and takes the touches until everything has come to rest.
 */
private fun slide(forward: Boolean): ContentTransform {
    val side = if (forward) 1 else -1
    return (slideInHorizontally(PageSlide) { side * it / 5 } + fadeIn(PageFade)) togetherWith
        (slideOutHorizontally(PageSlide) { -side * it / 8 } + fadeOut(PageFade))
}

private val PageSlide = spring(stiffness = 700f, visibilityThreshold = IntOffset.VisibilityThreshold)
private val PageFade = spring<Float>(stiffness = 1_400f)

/** Changes one part of the settings. */
typealias Update = ((IsleSettings) -> IsleSettings) -> Unit
