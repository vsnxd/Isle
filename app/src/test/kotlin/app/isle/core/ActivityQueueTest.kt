package app.isle.core

import org.junit.Test
import kotlin.random.Random
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

class ActivityQueueTest {

    private fun queueOf(vararg activities: LiveActivity) = activities.fold(ActivityQueue()) { queue, next -> queue.upsert(next) }
    private val ActivityQueue.ids get() = items.map { it.id }

    @Test
    fun `calls, timers, navigation, media, notifications, system alerts`() {
        val queue = queueOf(*ActivityTier.entries.reversed().map { activity(it.name, it) }.toTypedArray())
        assertEquals(listOf("CALL", "TIMER", "NAVIGATION", "MEDIA", "NOTIFICATION", "SYSTEM"), queue.ids)
    }

    @Test
    fun `the most recent comes first among equals`() {
        assertEquals(listOf("new", "old"), queueOf(activity("new", postedAt = 20), activity("old", postedAt = 10)).ids)
    }

    @Test
    fun `urgent comes before everything else`() {
        val doneTimer = activity("timer", ActivityTier.TIMER, urgent = true)
        assertEquals(listOf("timer", "call"), queueOf(activity("call", ActivityTier.CALL), doneTimer).ids)
    }

    @Test
    fun `an update keeps its place, so a chatty app cannot push itself forward`() {
        val queue = queueOf(activity("a", postedAt = 10), activity("b", postedAt = 20)).upsert(activity("a", postedAt = 99))
        assertEquals(listOf("b", "a"), queue.ids)
        assertEquals(10, queue["a"]?.postedAt)
        assertEquals(2, queue.size)
    }

    @Test
    fun `an update that changes the tier moves`() {
        val queue = queueOf(activity("a", ActivityTier.MEDIA), activity("b", ActivityTier.TIMER)).upsert(activity("a", ActivityTier.CALL))
        assertEquals(listOf("a", "b"), queue.ids)
    }

    @Test
    fun `removing works, and removing something unknown changes nothing`() {
        val queue = queueOf(activity("a"), activity("b"))
        assertEquals(listOf("b"), queue.remove("a").ids)
        assertSame(queue, queue.remove("nobody"))
        assertFalse("nobody" in queue)
    }

    @Test
    fun `the person's own order counts`() {
        val queue = queueOf(activity("music", ActivityTier.MEDIA), activity("timer", ActivityTier.TIMER))
        val reordered = queue.reordered(listOf(ActivityTier.MEDIA))
        assertEquals(listOf("music", "timer"), reordered.ids)
        assertTrue(reordered.outranks(checkNotNull(queue["music"]), checkNotNull(queue["timer"])))
        assertSame(reordered, reordered.reordered(reordered.order))
    }

    @Test
    fun `a damaged order is repaired without losing a tier`() {
        val order = ActivityTier.sanitise(listOf(ActivityTier.SYSTEM, ActivityTier.SYSTEM, ActivityTier.MEDIA))
        assertEquals(listOf(ActivityTier.SYSTEM, ActivityTier.MEDIA), order.take(2))
        assertEquals(ActivityTier.entries.toSet(), order.toSet())
        assertEquals(ActivityTier.entries.size, order.size)
    }

    @Test
    fun `being newer does not make something more important`() {
        val old = activity("old", postedAt = 1)
        val new = activity("new", postedAt = 2)
        assertFalse(ActivityQueue().outranks(new, old))
        assertFalse(ActivityQueue().outranks(old, new))
    }

    @Test
    fun `the result does not depend on the order of arrival`() {
        val random = Random(7)
        val activities = List(12) { activity("id$it", ActivityTier.entries[it % 6], urgent = it % 5 == 0, postedAt = it % 3L) }
        val expected = queueOf(*activities.toTypedArray())
        repeat(200) { assertEquals(expected, queueOf(*activities.shuffled(random).toTypedArray())) }
    }
}
