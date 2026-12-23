package app.isle.onboarding

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.isle.IsleGraph
import app.isle.R
import app.isle.settings.IsleSettings
import app.isle.settings.ui.IslandPreview
import app.isle.settings.ui.PreviewScene
import app.isle.settings.ui.fadingEdges
import app.isle.settings.ui.isShortWindow
import app.isle.settings.ui.rememberPreviewStage
import kotlinx.coroutines.delay

private enum class Step(vararg val scenes: PreviewScene) {
    WELCOME(PreviewScene.MUSIC, PreviewScene.CARD, PreviewScene.TWO, PreviewScene.ALERT, PreviewScene.TWO),
    ACCESSIBILITY(PreviewScene.EMPTY),
    NOTIFICATIONS(PreviewScene.MUSIC),
    BATTERY(PreviewScene.ALERT),
    READY(PreviewScene.TWO),
}

private const val SCENE_MS = 2_800L

/**
 * Explains one thing at a time, always before the system asks for it. Nothing here is a dead end:
 * every permission can be left for later.
 */
@Composable
fun Onboarding(graph: IsleGraph, access: Access, settings: IsleSettings) {
    var step by rememberSaveable { mutableStateOf(Step.WELCOME) }
    val stage = rememberPreviewStage(settings, PreviewScene.EMPTY)
    LaunchedEffect(stage, step) {
        // Once through and then still.
        for (scene in step.scenes) {
            stage.play(scene)
            delay(SCENE_MS)
        }
    }
    BackHandler(enabled = step != Step.WELCOME) { step = Step.entries[step.ordinal - 1] }

    fun next() {
        step = Step.entries[(step.ordinal + 1).coerceAtMost(Step.entries.lastIndex)]
    }
    fun finish() = graph.settings.update { it.copy(onboarded = true) }

    Column(
        Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Progress(step)
        // In a short window the words matter more than the picture.
        if (!isShortWindow()) {
            val height by animateDpAsState(
                if (step == Step.WELCOME || step == Step.READY) 240.dp else 150.dp,
                MaterialTheme.motionScheme.defaultSpatialSpec(),
                label = "preview",
            )
            IslandPreview(
                stage, settings, stringResource(R.string.preview_description),
                Modifier.widthIn(max = 640.dp),
                height = height,
            )
        }
        val motion = MaterialTheme.motionScheme
        AnimatedContent(
            targetState = step,
            modifier = Modifier.weight(1f).widthIn(max = 640.dp),
            transitionSpec = {
                val side = if (targetState > initialState) 1 else -1
                (slideInHorizontally(motion.defaultSpatialSpec()) { side * it / 4 } + fadeIn(motion.defaultEffectsSpec())) togetherWith
                    (slideOutHorizontally(motion.defaultSpatialSpec()) { -side * it / 4 } + fadeOut(motion.fastEffectsSpec()))
            },
            label = "step",
        ) { shown ->
            Column(
                Modifier.fillMaxSize().fadingEdges(16.dp).verticalScroll(rememberScrollState()).padding(vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                when (shown) {
                    Step.WELCOME -> Words(R.string.welcome_title, R.string.welcome_text)
                    Step.ACCESSIBILITY -> AccessibilityAccess(
                        graph = graph,
                        access = access,
                        hasConsent = settings.accessibilityConsent,
                        onConsent = { graph.settings.update { it.copy(accessibilityConsent = true) } },
                    )
                    Step.NOTIFICATIONS -> NotificationAccess(graph, access)
                    Step.BATTERY -> BatteryHelp(access)
                    Step.READY ->
                        if (access.accessibility) Words(R.string.ready_title, R.string.ready_text)
                        else Words(R.string.ready_later_title, R.string.ready_later_text)
                }
            }
        }
        Buttons(
            step = step,
            isDone = when (step) {
                Step.ACCESSIBILITY -> access.accessibility
                Step.NOTIFICATIONS -> access.notifications
                else -> true
            },
            canTour = access.islandRunning,
            onNext = ::next,
            onTour = {
                finish()
                graph.demo.startTour()
            },
            onFinish = ::finish,
        )
    }
}

@Composable
private fun Words(title: Int, text: Int) {
    Text(
        stringResource(title),
        Modifier.padding(horizontal = 4.dp).semantics { heading() },
        style = MaterialTheme.typography.displaySmall,
    )
    Text(
        stringResource(text),
        Modifier.padding(horizontal = 4.dp),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodyLarge,
    )
}

/** Dots, one of which stretches into a pill. */
@Composable
private fun Progress(step: Step) {
    val spoken = stringResource(R.string.step_of, step.ordinal + 1, Step.entries.size)
    Row(
        // Starts below the real island, which may already be there.
        Modifier.padding(top = 20.dp, bottom = 16.dp).clearAndSetSemantics { contentDescription = spoken },
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        for (entry in Step.entries) {
            val width by animateDpAsState(
                if (entry == step) 30.dp else 9.dp, MaterialTheme.motionScheme.defaultSpatialSpec(), label = "dot",
            )
            val color by animateColorAsState(
                if (entry <= step) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, label = "dotColor",
            )
            Box(Modifier.width(width).height(9.dp).background(color, CircleShape))
        }
    }
}

@Composable
private fun Buttons(
    step: Step,
    isDone: Boolean,
    canTour: Boolean,
    onNext: () -> Unit,
    onTour: () -> Unit,
    onFinish: () -> Unit,
) {
    Row(
        Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(top = 8.dp, bottom = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Spacer(Modifier.weight(1f))
        val tall = Modifier.heightIn(min = 52.dp)
        when {
            step == Step.WELCOME -> Button(onNext, tall) { Text(stringResource(R.string.welcome_next)) }
            step == Step.READY -> {
                if (canTour) OutlinedButton(onTour, tall) { Text(stringResource(R.string.ready_tour)) }
                Button(onFinish, tall) { Text(stringResource(R.string.ready_finish)) }
            }
            isDone -> Button(onNext, tall) { Text(stringResource(R.string.next)) }
            else -> TextButton(onNext, tall) { Text(stringResource(R.string.later)) }
        }
    }
}
