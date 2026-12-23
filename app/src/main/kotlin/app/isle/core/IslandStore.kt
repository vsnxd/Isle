package app.isle.core

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Runs [IslandMachine] and carries out its effects.
 *
 * Confined to the thread of [scope], which is the main thread in the app. Sources that work in the
 * background hop back before calling [dispatch].
 */
class IslandStore(
    private val scope: CoroutineScope,
    /** How long an alert really stays, given how long it would like to. Some people need more time. */
    private val timeToRead: (Long) -> Long = { it },
) {

    private val mutableModel = MutableStateFlow(IslandModel())
    val model: StateFlow<IslandModel> = mutableModel.asStateFlow()

    private val mutableCues = MutableSharedFlow<Cue>(
        extraBufferCapacity = 8,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    val cues: SharedFlow<Cue> = mutableCues.asSharedFlow()

    private var peekTimer: Job? = null

    fun dispatch(event: IslandEvent) {
        val step = IslandMachine.reduce(mutableModel.value, event)
        mutableModel.value = step.model
        step.effects.forEach(::carryOut)
    }

    private fun carryOut(effect: IslandEffect) {
        when (effect) {
            is IslandEffect.StartPeekTimer -> {
                peekTimer?.cancel()
                peekTimer = scope.launch {
                    delay(timeToRead(effect.durationMs))
                    dispatch(IslandEvent.PeekElapsed(effect.token))
                }
            }
            IslandEffect.StopPeekTimer -> peekTimer?.cancel()
            is IslandEffect.Play -> mutableCues.tryEmit(effect.cue)
        }
    }
}
