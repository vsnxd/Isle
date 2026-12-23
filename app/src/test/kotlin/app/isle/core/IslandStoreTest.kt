package app.isle.core

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

@OptIn(ExperimentalCoroutinesApi::class)
class IslandStoreTest {

    @Test
    fun `an alert collapses on time`() = runTest {
        val store = IslandStore(backgroundScope)
        store.dispatch(IslandEvent.Posted(alert("charging", durationMs = 2_000)))
        advanceTimeBy(1_999)
        runCurrent()
        assertIs<IslandState.Peek>(store.model.value.state)
        advanceTimeBy(2)
        runCurrent()
        assertEquals(IslandState.Idle, store.model.value.state)
    }

    @Test
    fun `an alert waits for people who need more time`() = runTest {
        val store = IslandStore(backgroundScope, timeToRead = { maxOf(it, 10_000) })
        store.dispatch(IslandEvent.Posted(alert("charging", durationMs = 2_000)))
        advanceTimeBy(9_999)
        runCurrent()
        assertIs<IslandState.Peek>(store.model.value.state)
        advanceTimeBy(2)
        runCurrent()
        assertEquals(IslandState.Idle, store.model.value.state)
    }

    @Test
    fun `an alert that comes again starts over`() = runTest {
        val store = IslandStore(backgroundScope)
        store.dispatch(IslandEvent.Posted(alert("ringer", durationMs = 2_000)))
        advanceTimeBy(1_500)
        store.dispatch(IslandEvent.Posted(alert("ringer", durationMs = 2_000)))
        advanceTimeBy(1_500)
        runCurrent()
        assertIs<IslandState.Peek>(store.model.value.state)
        advanceTimeBy(501)
        runCurrent()
        assertEquals(IslandState.Idle, store.model.value.state)
    }

    @Test
    fun `cues reach whoever listens`() = runTest {
        val store = IslandStore(backgroundScope)
        val heard = ArrayList<Cue>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { store.cues.toList(heard) }
        store.dispatch(IslandEvent.Posted(activity("music", ActivityTier.MEDIA)))
        store.dispatch(IslandEvent.Expand())
        store.dispatch(IslandEvent.Collapse)
        store.dispatch(IslandEvent.Dismiss())
        assertEquals(listOf(Cue.EXPAND, Cue.COLLAPSE, Cue.DISMISS), heard)
    }
}
