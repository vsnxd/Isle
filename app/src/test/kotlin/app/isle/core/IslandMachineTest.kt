package app.isle.core

import app.isle.core.IslandEvent.Blocked
import app.isle.core.IslandEvent.BringBack
import app.isle.core.IslandEvent.Collapse
import app.isle.core.IslandEvent.Configured
import app.isle.core.IslandEvent.Dismiss
import app.isle.core.IslandEvent.Expand
import app.isle.core.IslandEvent.Foreground
import app.isle.core.IslandEvent.Held
import app.isle.core.IslandEvent.OpenQuickActions
import app.isle.core.IslandEvent.PeekElapsed
import app.isle.core.IslandEvent.Posted
import app.isle.core.IslandEvent.Removed
import app.isle.core.IslandEvent.Switch
import app.isle.core.IslandEvent.TouchedOutside
import org.junit.Test
import kotlin.random.Random
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class IslandMachineTest {

    private var model = IslandModel()
    private var effects = emptyList<IslandEffect>()

    private fun send(vararg events: IslandEvent) {
        for (event in events) {
            val step = IslandMachine.reduce(model, event)
            model = step.model
            effects = step.effects
        }
    }

    private val state get() = model.state
    private val cues get() = effects.filterIsInstance<IslandEffect.Play>().map { it.cue }
    private val timer get() = effects.filterIsInstance<IslandEffect.StartPeekTimer>().single()

    private val call = activity("call", ActivityTier.CALL)
    private val timerActivity = activity("timer", ActivityTier.TIMER)
    private val music = activity("music", ActivityTier.MEDIA)
    private val parcel = activity("parcel", ActivityTier.NOTIFICATION)

    // region Resting states

    @Test
    fun `an ongoing activity makes the idle pill compact, and it goes back when that ends`() {
        assertEquals(IslandState.Idle, state)
        send(Posted(music))
        assertEquals(IslandState.Compact(music), state)
        send(Removed("music"))
        assertEquals(IslandState.Idle, state)
    }

    @Test
    fun `a second activity splits the island, with the more important one in the pill`() {
        send(Posted(music), Posted(timerActivity))
        assertEquals(IslandState.Split(main = timerActivity, bubble = music), state)
        send(Removed("timer"))
        assertEquals(IslandState.Compact(music), state)
    }

    @Test
    fun `without split only the most important activity shows`() {
        send(Configured(ActivityTier.DefaultOrder, allowSplit = false), Posted(music), Posted(timerActivity))
        assertEquals(IslandState.Compact(timerActivity), state)
    }

    @Test
    fun `an update replaces what is on screen without any haptic`() {
        send(Posted(music))
        val next = music.copy(content = ActivityContent.Progress("next", "track", 0.5f))
        send(Posted(next))
        assertEquals(IslandState.Compact(next), state)
        assertEquals(emptyList(), effects)
    }

    @Test
    fun `a new order moves another activity into the pill`() {
        send(Posted(music), Posted(timerActivity))
        send(Configured(listOf(ActivityTier.MEDIA, ActivityTier.TIMER), allowSplit = true))
        assertEquals(IslandState.Split(main = music, bubble = timerActivity), state)
    }

    // endregion

    // region Peek

    @Test
    fun `an alert peeks and collapses by itself`() {
        send(Posted(music), Posted(alert("charging", durationMs = 2_500)))
        assertEquals("charging", assertIs<IslandState.Peek>(state).alert.id)
        assertEquals(2_500, timer.durationMs)
        assertEquals(listOf(Cue.PEEK), cues)
        send(PeekElapsed(timer.token))
        assertEquals(IslandState.Compact(music), state)
    }

    @Test
    fun `a timer that belongs to an earlier alert is ignored`() {
        send(Posted(alert("first")))
        val stale = timer.token
        send(Dismiss(), Posted(alert("second")), PeekElapsed(stale))
        assertEquals("second", assertIs<IslandState.Peek>(state).alert.id)
    }

    @Test
    fun `a more important alert goes first, and the interrupted one comes back`() {
        val message = alert("message", ActivityTier.NOTIFICATION)
        val battery = alert("battery", ActivityTier.SYSTEM)
        send(Posted(battery), Posted(message))
        assertEquals(IslandState.Peek(message), state)
        send(PeekElapsed(timer.token))
        assertEquals(IslandState.Peek(battery), state)
        send(PeekElapsed(timer.token))
        assertEquals(IslandState.Idle, state)
    }

    @Test
    fun `an alert of the same importance waits for its turn`() {
        send(Posted(alert("a")), Posted(alert("b")))
        assertEquals("a", assertIs<IslandState.Peek>(state).alert.id)
        assertEquals(listOf("b"), model.waiting.map { it.id })
    }

    @Test
    fun `the same alert again is updated in place and stays longer`() {
        send(Posted(alert("ringer")))
        val before = timer.token
        send(Posted(alert("ringer")))
        assertIs<IslandState.Peek>(state)
        assertNotEquals(before, timer.token)
        assertTrue(model.waiting.isEmpty())
    }

    @Test
    fun `an alert that waits and comes again as more important shows only once`() {
        send(Posted(alert("shown", ActivityTier.NOTIFICATION)), Posted(alert("again", ActivityTier.SYSTEM)))
        send(Posted(alert("again", ActivityTier.CALL)))
        assertEquals("again", assertIs<IslandState.Peek>(state).alert.id)
        assertEquals(listOf("shown"), model.waiting.map { it.id })
    }

    @Test
    fun `only the most important alerts are kept waiting`() {
        send(Posted(alert("shown", ActivityTier.NOTIFICATION)))
        send(Posted(alert("s1")), Posted(alert("s2")), Posted(alert("s3")), Posted(alert("s4")))
        send(Posted(alert("message", ActivityTier.NOTIFICATION)))
        assertEquals(IslandMachine.MAX_WAITING_ALERTS, model.waiting.size)
        assertEquals("message", model.waiting.first().id)
    }

    @Test
    fun `an alert under the finger does not disappear, and stays a moment after letting go`() {
        send(Posted(alert("message")))
        val token = timer.token
        send(Held(true), PeekElapsed(token))
        assertIs<IslandState.Peek>(state)
        send(Held(false))
        assertEquals(IslandMachine.RELEASE_GRACE_MS, timer.durationMs)
        send(PeekElapsed(timer.token))
        assertEquals(IslandState.Idle, state)
    }

    // endregion

    // region Urgent

    @Test
    fun `a ringing call opens by itself, over an alert as well`() {
        send(Posted(alert("charging")), Posted(ringing()))
        assertEquals(IslandState.Expanded(Card.Activity(ringing())), state)
        assertEquals("call", model.autoExpandedId)
        assertEquals(listOf(Cue.EXPAND), cues)
    }

    @Test
    fun `once answered, a card that opened by itself closes again`() {
        send(Posted(ringing()), Posted(call))
        assertEquals(IslandState.Compact(call), state)
        assertEquals(listOf(Cue.COLLAPSE), cues)
    }

    @Test
    fun `a card the person opened stays open when the call is answered`() {
        send(Posted(ringing()), Collapse, Expand(), Posted(call))
        assertEquals(IslandState.Expanded(Card.Activity(call)), state)
    }

    @Test
    fun `ringing twice opens only once`() {
        send(Posted(ringing()), Collapse, Posted(ringing()))
        assertIs<IslandState.Compact>(state)
    }

    @Test
    fun `a finished timer comes back even after it was dismissed`() {
        send(Posted(timerActivity), Dismiss())
        assertEquals(IslandState.Idle, state)
        send(Posted(timerActivity.copy(urgent = true)))
        assertIs<IslandState.Expanded>(state)
    }

    // endregion

    // region Card

    @Test
    fun `expand opens the pill, or the bubble when asked for it`() {
        send(Posted(timerActivity), Posted(music), Expand())
        assertEquals(IslandState.Expanded(Card.Activity(timerActivity)), state)
        send(Collapse, Expand("music"))
        assertEquals(IslandState.Expanded(Card.Activity(music)), state)
        send(Collapse)
        assertEquals(IslandState.Split(main = music, bubble = timerActivity), state, "the bubble was swapped in")
    }

    @Test
    fun `there is nothing to expand in the empty pill`() {
        send(Expand())
        assertEquals(IslandState.Idle, state)
        assertEquals(listOf(Cue.LIMIT), cues)
    }

    @Test
    fun `alerts wait while a card is open and follow when it closes`() {
        send(Posted(music), Expand(), Posted(alert("battery")))
        assertIs<IslandState.Expanded>(state)
        send(Collapse)
        assertEquals("battery", assertIs<IslandState.Peek>(state).alert.id)
        send(PeekElapsed(timer.token))
        assertEquals(IslandState.Compact(music), state)
    }

    @Test
    fun `touching outside closes a card and nothing else`() {
        send(Posted(music), TouchedOutside)
        assertEquals(IslandState.Compact(music), state)
        send(Expand(), TouchedOutside)
        assertEquals(IslandState.Compact(music), state)
        send(OpenQuickActions, TouchedOutside)
        assertEquals(IslandState.Compact(music), state)
    }

    @Test
    fun `a card closes when its activity ends`() {
        send(Posted(music), Posted(parcel), Expand(), Removed("music"))
        assertEquals(IslandState.Compact(parcel), state)
    }

    @Test
    fun `a message card stays while the reply is on its way`() {
        val sending = ActivityContent.Message("Noor", "Hi", canReply = true, delivery = ActivityContent.Message.Delivery.SENDING)
        val message = alert("message", ActivityTier.NOTIFICATION).copy(content = sending)
        send(Posted(message), Expand(), Removed("message"))
        assertIs<IslandState.Expanded>(state)
    }

    @Test
    fun `quick actions open from the empty pill`() {
        send(OpenQuickActions)
        assertEquals(IslandState.Expanded(Card.QuickActions), state)
        send(Dismiss())
        assertEquals(IslandState.Idle, state)
    }

    // endregion

    // region Switching and dismissing

    @Test
    fun `swiping goes round through all activities in both directions`() {
        send(Posted(timerActivity), Posted(music), Posted(parcel))
        fun main() = state.mainActivity?.id
        assertEquals("timer", main())
        send(Switch(1)); assertEquals("music", main())
        send(Switch(1)); assertEquals("parcel", main())
        send(Switch(1)); assertEquals("timer", main())
        send(Switch(-1)); assertEquals("parcel", main())
        assertEquals(listOf(Cue.SWITCH), cues)
    }

    @Test
    fun `swiping an open card opens the next one`() {
        send(Posted(timerActivity), Posted(music), Expand(), Switch(1))
        assertEquals(IslandState.Expanded(Card.Activity(music)), state)
    }

    @Test
    fun `a single activity cannot be switched`() {
        send(Posted(music), Switch(1))
        assertEquals(IslandState.Compact(music), state)
        assertEquals(listOf(Cue.LIMIT), cues)
    }

    @Test
    fun `something more important takes the pill back, an update does not`() {
        send(Posted(timerActivity), Posted(music), Switch(1), Posted(timerActivity))
        assertEquals("music", state.mainActivity?.id)
        send(Posted(call))
        assertEquals("call", state.mainActivity?.id)
        assertNull(model.focusId)
    }

    @Test
    fun `a dismissed activity stays away until it starts anew`() {
        send(Posted(music), Dismiss())
        assertEquals(IslandState.Idle, state)
        assertEquals(listOf(Cue.DISMISS), cues)
        send(Posted(music))
        assertEquals(IslandState.Idle, state, "an update does not bring it back")
        send(Removed("music"), Posted(music))
        assertEquals(IslandState.Compact(music), state)
    }

    @Test
    fun `dismissing the bubble keeps the pill`() {
        send(Posted(timerActivity), Posted(music), Dismiss("music"))
        assertEquals(IslandState.Compact(timerActivity), state)
    }

    // endregion

    // region Hiding

    @Test
    fun `dismissed activities come back, the latest first`() {
        send(Posted(timerActivity), Posted(music), Dismiss("timer"), Dismiss("music"))
        assertEquals(IslandState.Idle, state)
        send(BringBack)
        assertEquals(IslandState.Compact(music), state)
        assertEquals(listOf(Cue.SWITCH), cues)
        send(BringBack)
        assertEquals(IslandState.Split(timerActivity, music), state)
        send(BringBack)
        assertEquals(listOf(Cue.LIMIT), cues, "nothing is left")
    }

    @Test
    fun `an activity that ended meanwhile does not come back`() {
        send(Posted(timerActivity), Posted(music), Dismiss("timer"), Dismiss("music"), Removed("music"), BringBack)
        assertEquals(IslandState.Compact(timerActivity), state)
        send(Dismiss(), Removed("timer"), BringBack)
        assertEquals(IslandState.Idle, state)
        assertEquals(listOf(Cue.LIMIT), cues)
    }

    @Test
    fun `swiping past the only activity brings back a dismissed one`() {
        send(Posted(timerActivity), Posted(music), Dismiss("timer"), Switch(1))
        assertEquals(IslandState.Split(timerActivity, music), state)
        model = IslandModel()
        send(Posted(timerActivity), Posted(music), Posted(parcel), Dismiss("timer"), Switch(1))
        assertEquals(IslandState.Split(parcel, music), state, "with two on show it just switches")
    }

    @Test
    fun `bringing back leaves alerts and quick actions alone`() {
        send(Posted(music), Dismiss(), Posted(alert("battery")), BringBack)
        assertIs<IslandState.Peek>(state)
        send(Collapse, OpenQuickActions, BringBack)
        assertEquals(IslandState.Expanded(Card.QuickActions), state)
        send(Collapse, BringBack)
        assertEquals(IslandState.Compact(music), state)
    }

    private val stacked = Configured(ActivityTier.DefaultOrder, allowSplit = false, stacks = true)

    @Test
    fun `stacked activities lie under the one on show, the next one first`() {
        send(stacked, Posted(timerActivity))
        assertEquals(emptyList(), model.behind, "one is no stack")
        send(Posted(music), Posted(parcel), Posted(call))
        assertEquals(IslandState.Compact(call), state)
        assertEquals(listOf(timerActivity, music), model.behind, "no more edges than anyone can count")
        send(Switch(1))
        assertEquals(IslandState.Compact(timerActivity), state)
        assertEquals(listOf(music, parcel), model.behind)
        send(Expand())
        assertEquals(listOf(music, parcel), model.behind, "a card can be swiped as well")
        send(OpenQuickActions)
        assertEquals(emptyList(), model.behind)
    }

    @Test
    fun `without stacking nothing lies underneath`() {
        send(Posted(timerActivity), Posted(music))
        assertEquals(emptyList(), model.behind)
        send(stacked)
        assertEquals(IslandState.Compact(timerActivity), state)
        assertEquals(listOf(music), model.behind)
        send(Posted(alert("battery")))
        assertEquals(emptyList(), model.behind, "an alert is not part of the stack")
    }

    @Test
    fun `an activity leaves the island while its app is open`() {
        val clock = timerActivity.copy(packageName = "clock")
        val player = music.copy(packageName = "player")
        send(Posted(clock), Posted(player))
        assertEquals(IslandState.Split(clock, player), state)
        send(Foreground("clock"))
        assertEquals(IslandState.Compact(player), state)
        send(Foreground("home"))
        assertEquals(IslandState.Split(clock, player), state)
    }

    @Test
    fun `with nothing else going on the island is empty meanwhile`() {
        val player = music.copy(packageName = "player")
        send(Posted(player), Foreground("player"))
        assertEquals(IslandState.Idle, state)
        send(Posted(player))
        assertEquals(IslandState.Idle, state, "the next track changes nothing")
        send(Dismiss(), BringBack)
        assertEquals(IslandState.Idle, state)
        assertEquals(listOf(Cue.LIMIT), cues)
        send(Foreground("home"))
        assertEquals(IslandState.Compact(player), state)
    }

    @Test
    fun `what the person swiped to is back when they leave its app`() {
        val clock = timerActivity.copy(packageName = "clock")
        val player = music.copy(packageName = "player")
        send(Posted(clock), Posted(player), Switch(1), Foreground("player"))
        assertEquals(IslandState.Compact(clock), state)
        send(Foreground("home"))
        assertEquals(IslandState.Split(player, clock), state)
    }

    @Test
    fun `ringing and open cards do not care which app is open`() {
        val phone = ringing().copy(packageName = "phone")
        send(Foreground("phone"), Posted(music), Posted(phone))
        assertEquals(IslandState.Expanded(Card.Activity(phone)), state)
        val player = music.copy(packageName = "player")
        model = IslandModel()
        send(Posted(timerActivity), Posted(player), Switch(1), Expand())
        send(Foreground("player"))
        assertEquals(IslandState.Expanded(Card.Activity(player)), state)
        send(Collapse)
        assertEquals(IslandState.Compact(timerActivity), state)
    }

    @Test
    fun `while hidden, activities are remembered and alerts are not`() {
        send(Blocked(setOf(Blocker.FULLSCREEN)), Posted(music), Posted(alert("battery")))
        assertEquals(IslandState.Hidden, state)
        assertEquals(emptyList(), effects)
        send(Blocked(emptySet()))
        assertEquals(IslandState.Compact(music), state)
    }

    @Test
    fun `it stays hidden until the last reason is gone`() {
        send(Blocked(setOf(Blocker.FULLSCREEN, Blocker.GAME)), Blocked(setOf(Blocker.GAME)))
        assertEquals(IslandState.Hidden, state)
        send(Blocked(emptySet()))
        assertEquals(IslandState.Idle, state)
    }

    @Test
    fun `a call that rings while hidden opens as soon as there is room`() {
        send(Blocked(setOf(Blocker.LOCK_SCREEN)), Posted(ringing()))
        assertEquals(IslandState.Hidden, state)
        send(Blocked(emptySet()))
        assertEquals(IslandState.Expanded(Card.Activity(ringing())), state)
    }

    @Test
    fun `nothing the person does reaches a hidden island`() {
        send(Posted(music), Posted(parcel), Blocked(setOf(Blocker.GAME)))
        for (event in listOf(Expand(), Collapse, Dismiss(), Switch(1), OpenQuickActions, TouchedOutside, Held(true))) {
            send(event)
            assertEquals(IslandState.Hidden, state)
            assertEquals(emptyList(), effects, "$event")
        }
    }

    // endregion

    // region Several cards

    private fun several(cards: Int = 4, stacks: Boolean = false) {
        send(Configured(ActivityTier.DefaultOrder, allowSplit = !stacks, stacks = stacks, cards = cards))
        send(Posted(timerActivity), Posted(music), Posted(parcel))
    }

    @Test
    fun `an open card leaves the others in the pill`() {
        several()
        assertEquals(IslandState.Hidden, model.pill)
        send(Expand())
        assertEquals(IslandState.Expanded(Card.Activity(timerActivity), listOf(music, parcel)), state)
        assertEquals(IslandState.Split(music, parcel), model.pill)
        assertEquals(emptyList(), model.fan)
        send(Collapse)
        assertEquals(IslandState.Split(timerActivity, music), state)
        assertEquals(IslandState.Hidden, model.pill)
    }

    @Test
    fun `stacked activities keep their edges, but under the pill`() {
        several(stacks = true)
        assertEquals(listOf(music, parcel), model.behind)
        assertEquals(1, model.edgesAboveCard, "known before the card is out")
        send(Expand())
        assertEquals(1, model.edgesAboveCard)
        assertEquals(IslandState.Compact(music), model.pill)
        assertEquals(listOf(parcel), model.pillBehind)
        assertEquals(emptyList(), model.behind)
    }

    @Test
    fun `swiping changes which card is open`() {
        several()
        send(Expand(), Switch(1))
        assertEquals(IslandState.Expanded(Card.Activity(music), listOf(parcel, timerActivity)), state)
        assertEquals(IslandState.Split(parcel, timerActivity), model.pill)
        send(Switch(-1), Switch(-1))
        assertEquals(IslandState.Expanded(Card.Activity(parcel), listOf(timerActivity, music)), state)
    }

    @Test
    fun `expanding once more fans out all cards, and dismissing goes back step by step`() {
        several()
        send(Expand(), Expand("timer"))
        assertEquals(listOf(Cue.EXPAND), cues)
        assertEquals(listOf(music, parcel), model.fan)
        assertEquals(IslandState.Idle, model.pill, "nothing is left for it")
        send(Expand("timer"))
        assertEquals(listOf(Cue.LIMIT), cues)

        send(Switch(1))
        assertEquals(music, state.mainActivity)
        assertEquals(listOf(parcel, timerActivity), model.fan)

        send(Dismiss("music"))
        assertEquals(IslandState.Expanded(Card.Activity(music), listOf(parcel, timerActivity)), state)
        send(Dismiss("music"))
        assertIs<IslandState.Split>(state)
        assertTrue(model.dismissed.isEmpty(), "closing a card is not dismissing")
    }

    @Test
    fun `a touch outside closes all cards at once`() {
        several()
        send(Expand(), Expand(), TouchedOutside)
        assertIs<IslandState.Split>(state)
        assertEquals(emptyList(), model.fan)
    }

    @Test
    fun `cards that do not fit stay in the pill`() {
        several(cards = 2)
        send(Expand(), Expand())
        assertEquals(listOf(music), model.fan)
        assertEquals(IslandState.Compact(parcel), model.pill)

        several(cards = 1)
        send(Expand())
        assertEquals(listOf(Cue.LIMIT), cues)
        assertEquals(emptyList(), model.fan)
    }

    @Test
    fun `the pill above a card opens what it shows`() {
        several()
        send(Expand(), Expand("parcel"))
        assertEquals(IslandState.Expanded(Card.Activity(parcel), listOf(timerActivity, music)), state)
        assertEquals(listOf(Cue.SWITCH), cues)
    }

    @Test
    fun `cards follow what happens to their activities`() {
        several()
        send(Expand(), Expand(), Removed("music"))
        assertEquals(listOf(parcel), model.fan)
        send(Removed("timer"))
        assertEquals(parcel, state.mainActivity, "the next one moves up")
        assertEquals(IslandState.Hidden, model.pill, "and is alone")
        val later = parcel.copy(appName = "Post")
        send(Posted(music), Posted(later))
        assertEquals(IslandState.Expanded(Card.Activity(later), listOf(music)), state)
    }

    @Test
    fun `a ringing call takes the first place and folds the others`() {
        several()
        send(Expand(), Expand(), Posted(ringing()))
        assertEquals(IslandState.Expanded(Card.Activity(ringing()), listOf(timerActivity, music, parcel)), state)
    }

    @Test
    fun `whoever only wants one activity gets its card alone`() {
        several(cards = 0)
        send(Expand())
        assertEquals(IslandState.Expanded(Card.Activity(timerActivity)), state)
        assertEquals(emptySet(), model.hangs)
    }

    // endregion

    /** Throws thousands of random but repeatable sequences at the machine and checks what must always hold. */
    @Test
    fun `no sequence of events leads to an impossible state`() {
        val ids = listOf("a", "b", "c", "d", "e")
        repeat(3_000) { seed ->
            val random = Random(seed)
            model = IslandModel()
            repeat(40) { step ->
                val id = ids.random(random)
                val event = when (random.nextInt(14)) {
                    0, 1, 2 -> Posted(activity(id, ActivityTier.entries.random(random), urgent = random.nextInt(4) == 0, postedAt = step.toLong()))
                    3, 4 -> Posted(alert("alert-$id", ActivityTier.entries.random(random)))
                    5 -> Removed(if (random.nextBoolean()) id else "alert-$id")
                    6 -> Expand(id.takeIf { random.nextBoolean() })
                    7 -> Collapse
                    8 -> Dismiss(id.takeIf { random.nextBoolean() })
                    9 -> Switch(if (random.nextBoolean()) 1 else -1)
                    10 -> PeekElapsed(model.peekToken)
                    11 -> Held(random.nextBoolean())
                    12 -> Blocked(if (random.nextBoolean()) setOf(Blocker.entries.random(random)) else emptySet())
                    else -> listOf(OpenQuickActions, TouchedOutside, BringBack, Foreground(null), Configured(ActivityTier.entries.shuffled(random), random.nextBoolean(), random.nextBoolean(), random.nextInt(5))).random(random)
                }
                send(event)
                checkInvariants("seed $seed, step $step, $event")
            }
        }
    }

    private fun checkInvariants(where: String) {
        assertEquals(model.blockers.isNotEmpty(), state is IslandState.Hidden, where)
        assertTrue(model.waiting.size <= IslandMachine.MAX_WAITING_ALERTS, where)
        assertEquals(model.waiting.distinctBy { it.id }, model.waiting, where)
        assertEquals(ActivityTier.entries.toSet(), model.queue.order.toSet(), where)
        assertTrue(model.behind.none { it.id == state.mainActivity?.id } && model.behind.all { it in model.visible }, where)
        when (val now = state) {
            is IslandState.Compact -> assertTrue(now.main in model.visible, where)
            is IslandState.Split -> {
                assertTrue(now.main in model.visible && now.bubble in model.visible, where)
                assertNotEquals(now.main.id, now.bubble.id, where)
                assertTrue(model.allowSplit, where)
            }
            IslandState.Idle -> assertTrue(model.visible.isEmpty(), where)
            is IslandState.Peek -> assertTrue(now.alert.isBrief && model.waiting.none { it.id == now.alert.id }, where)
            is IslandState.Expanded -> {
                val top = now.mainActivity?.id
                if (model.cards == 0 || top == null || top !in model.queue) assertTrue(now.others.isEmpty(), where)
                else assertEquals(model.visible.map { it.id }.toSet() - top, now.others.map { it.id }.toSet(), where)
                assertEquals(now.others.distinctBy { it.id }, now.others, where)
                if (now.isFanned) assertTrue(now.others.isNotEmpty() && model.cards > 1, where)
                // Every activity is in exactly one place: open, or in the pill.
                assertEquals(now.others.isEmpty(), model.pill is IslandState.Hidden, where)
                assertTrue(model.fan.size < maxOf(model.cards, 1), where)
                assertTrue(model.fan.none { it.id == model.pill.mainActivity?.id || it.id == top }, where)
                if (now.others.isNotEmpty()) assertTrue(checkNotNull(top) in model.hangs, where)
            }
            IslandState.Hidden -> Unit
        }
        if (state !is IslandState.Peek && state !is IslandState.Expanded) assertTrue(model.waiting.isEmpty(), where)
        if (state !is IslandState.Peek) assertFalse(effects.any { it is IslandEffect.StartPeekTimer }, where)
    }
}
