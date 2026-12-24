package app.isle.core

/**
 * The island's rules, as a pure function: same model and event in, same model and effects out.
 *
 * | From \ Event      | Posted (brief) | Posted (urgent) | Expand   | Collapse | Dismiss        | Switch   | Blocked |
 * |-------------------|----------------|-----------------|----------|----------|----------------|----------|---------|
 * | Hidden            | dropped        | queued          | -        | -        | -              | -        | Hidden  |
 * | Idle              | Peek           | Expanded        | limit    | -        | limit          | limit    | Hidden  |
 * | Compact / Split   | Peek           | Expanded        | Expanded | -        | hides activity | next one | Hidden  |
 * | Peek              | by importance  | Expanded        | Expanded | resting  | resting        | limit    | Hidden  |
 * | Expanded          | waits          | Expanded        | limit    | resting  | resting        | next one | Hidden  |
 *
 * Switch brings back a dismissed activity when there is no next one. BringBack does so in any state but
 * Peek and Hidden.
 *
 * With several activities, Expand on the open card brings out the cards of the others, and Dismiss puts
 * them back before it closes the last one. See [IslandState.Expanded].
 *
 * "Resting" is Idle, Compact or Split, depending on what is in the queue.
 */
object IslandMachine {

    data class Step(val model: IslandModel, val effects: List<IslandEffect>)

    fun reduce(model: IslandModel, event: IslandEvent): Step = Reduction(model).run(event)

    /** Older alerts than this are stale by the time they could be shown. */
    const val MAX_WAITING_ALERTS = 3

    /** After a held alert is released it stays at least this long. */
    const val RELEASE_GRACE_MS = 1_600L
}

private class Reduction(private var model: IslandModel) {

    private val effects = ArrayList<IslandEffect>(2)

    fun run(event: IslandEvent): IslandMachine.Step {
        when (event) {
            is IslandEvent.Posted ->
                if (event.activity.isBrief) postBrief(event.activity) else postOngoing(event.activity)
            is IslandEvent.Removed -> remove(event.id)
            is IslandEvent.Expand -> expand(event.id)
            IslandEvent.Collapse -> collapse()
            is IslandEvent.Dismiss -> dismiss(event.id)
            is IslandEvent.Switch -> switch(event.step)
            IslandEvent.BringBack -> bringBack()
            IslandEvent.OpenQuickActions -> openQuickActions()
            IslandEvent.TouchedOutside -> if (model.state is IslandState.Expanded) collapse()
            is IslandEvent.Held -> hold(event.held)
            is IslandEvent.PeekElapsed -> peekElapsed(event.token)
            is IslandEvent.Blocked -> block(event.blockers)
            is IslandEvent.Foreground -> bringToFront(event.packageName)
            is IslandEvent.Configured -> configure(event)
        }
        refreshOthers()
        return IslandMachine.Step(model, effects)
    }

    // region Sources

    private fun postOngoing(activity: LiveActivity) {
        val previous = model.queue[activity.id]
        val startsRinging = activity.urgent && previous?.urgent != true
        val stopsRinging = !activity.urgent && previous?.urgent == true

        model = model.copy(
            queue = model.queue.upsert(activity),
            dismissed = if (startsRinging) model.dismissed - activity.id else model.dismissed,
        )
        val current = checkNotNull(model.queue[activity.id])

        // Something more important arrived than the activity the user swiped to.
        val focused = model.focusId?.let { model.queue[it] }
        if (previous == null && focused != null && model.queue.outranks(current, focused)) {
            model = model.copy(focusId = null)
        }

        val state = model.state
        when {
            state is IslandState.Hidden -> Unit
            startsRinging -> {
                stopPeek()
                show(current, automatic = true)
                play(Cue.EXPAND)
            }
            state.isCardFor(activity.id) ->
                if (stopsRinging && model.autoExpandedId == activity.id) {
                    leaveCard()
                    play(Cue.COLLAPSE)
                } else {
                    model = model.copy(state = model.opened(current, isFanned))
                }
            state is IslandState.Expanded || state is IslandState.Peek -> Unit
            else -> rest()
        }
    }

    private fun postBrief(alert: LiveActivity) {
        when (val state = model.state) {
            // An alert that turns up late is worse than none.
            IslandState.Hidden -> Unit
            is IslandState.Expanded ->
                if (state.isCardFor(alert.id)) {
                    model = model.copy(state = IslandState.Expanded(Card.Activity(alert)))
                } else {
                    enqueue(alert)
                }
            is IslandState.Peek -> when {
                state.alert.id == alert.id -> peek(alert)
                model.queue.outranks(alert, state.alert) -> {
                    enqueue(state.alert)
                    peek(alert)
                }
                else -> enqueue(alert)
            }
            else -> {
                peek(alert)
                play(Cue.PEEK)
            }
        }
    }

    private fun remove(id: String) {
        model = model.copy(
            queue = model.queue.remove(id),
            waiting = model.waiting.filterNot { it.id == id },
            dismissed = model.dismissed - id,
            focusId = model.focusId.takeUnless { it == id },
        )
        val state = model.state
        when {
            state is IslandState.Hidden -> Unit
            state is IslandState.Peek -> if (state.alert.id == id) endPeek()
            state is IslandState.Expanded -> if (state.isCardFor(id) && !state.isDelivering()) {
                // Of several open cards the next one moves up.
                val next = state.others.firstOrNull { it.id != id }
                if (state.isFanned && next != null) show(next, automatic = false) else leaveCard()
            }
            else -> rest()
        }
    }

    // endregion

    // region User

    private fun expand(id: String?) {
        (model.state as? IslandState.Expanded)?.let { return expandFurther(it, id) }
        val target = when (val state = model.state) {
            is IslandState.Compact -> state.main
            is IslandState.Split -> if (id == state.bubble.id) state.bubble else state.main
            is IslandState.Peek -> state.alert
            is IslandState.Expanded, IslandState.Idle -> null
            IslandState.Hidden -> return
        }
        if (target == null) return play(Cue.LIMIT)
        stopPeek()
        if (target.id in model.queue) model = model.copy(focusId = target.id)
        show(target, automatic = false)
        play(Cue.EXPAND)
    }

    /** A card is open already. */
    private fun expandFurther(state: IslandState.Expanded, id: String?) {
        val other = state.others.firstOrNull { it.id == id }
        when {
            other != null -> {
                model = model.copy(focusId = other.id)
                show(other, automatic = false)
                play(Cue.SWITCH)
            }
            state.others.isEmpty() || state.isFanned || model.cards < 2 -> play(Cue.LIMIT)
            else -> {
                model = model.copy(state = state.copy(isFanned = true), autoExpandedId = null)
                play(Cue.EXPAND)
            }
        }
    }

    private fun collapse() {
        when (model.state) {
            is IslandState.Expanded -> {
                leaveCard()
                play(Cue.COLLAPSE)
            }
            is IslandState.Peek -> {
                endPeek()
                play(Cue.DISMISS)
            }
            else -> Unit
        }
    }

    private fun dismiss(id: String?) {
        when (val state = model.state) {
            is IslandState.Expanded ->
                if (state.isFanned) {
                    model = model.copy(state = state.copy(isFanned = false))
                    play(Cue.COLLAPSE)
                } else {
                    collapse()
                }
            is IslandState.Peek -> collapse()
            is IslandState.Compact -> hideActivity(state.main.id)
            is IslandState.Split -> hideActivity(if (id == state.bubble.id) id else state.main.id)
            IslandState.Idle -> play(Cue.LIMIT)
            IslandState.Hidden -> Unit
        }
    }

    private fun hideActivity(id: String) {
        model = model.copy(
            // Moved to the end, in case it has been here before.
            dismissed = model.dismissed - id + id,
            focusId = model.focusId.takeUnless { it == id },
        )
        rest()
        play(Cue.DISMISS)
    }

    private fun switch(step: Int) {
        val state = model.state
        if (state is IslandState.Hidden) return
        val items = model.visible
        val index = items.indexOfFirst { it.id == state.mainActivity?.id }
        // Nothing else to switch to, except for what was waved away.
        if (items.size == 1 && index == 0 && model.dismissedLast != null) return bringBack()
        if (items.size < 2 || index < 0 || state is IslandState.Peek) return play(Cue.LIMIT)

        val next = items[Math.floorMod(index + step, items.size)]
        model = model.copy(focusId = next.id)
        if (state is IslandState.Expanded) show(next, automatic = false) else rest()
        play(Cue.SWITCH)
    }

    private fun bringBack() {
        val state = model.state
        if (state is IslandState.Hidden) return
        val activity = model.dismissedLast
        val isBusy = state is IslandState.Peek || state is IslandState.Expanded && state.mainActivity == null
        if (activity == null || isBusy) return play(Cue.LIMIT)
        model = model.copy(dismissed = model.dismissed - activity.id, focusId = activity.id)
        if (state is IslandState.Expanded) show(activity, automatic = false) else rest()
        play(Cue.SWITCH)
    }

    private fun openQuickActions() {
        if (model.state is IslandState.Hidden) return
        stopPeek()
        model = model.copy(state = IslandState.Expanded(Card.QuickActions), autoExpandedId = null)
        play(Cue.EXPAND)
    }

    private fun hold(held: Boolean) {
        val state = model.state as? IslandState.Peek ?: return
        if (held == model.peekHeld) return
        if (held) {
            stopPeek()
            model = model.copy(peekHeld = true)
        } else {
            startPeekTimer(minOf(state.alert.peekDuration, IslandMachine.RELEASE_GRACE_MS))
        }
    }

    // endregion

    // region Environment

    private fun peekElapsed(token: Long) {
        if (model.state is IslandState.Peek && token == model.peekToken && !model.peekHeld) endPeek()
    }

    private fun block(blockers: Set<Blocker>) {
        if (blockers == model.blockers) return
        model = model.copy(blockers = blockers)
        if (blockers.isNotEmpty()) {
            stopPeek()
            model = model.copy(
                state = IslandState.Hidden,
                waiting = emptyList(),
                autoExpandedId = null,
            )
        } else {
            val ringing = model.visible.firstOrNull { it.urgent }
            if (ringing != null) show(ringing, automatic = true) else rest()
        }
    }

    /** The open app shows its own activity, so the island moves on or empties. An open card stays. */
    private fun bringToFront(packageName: String?) {
        if (packageName == model.foreground) return
        model = model.copy(foreground = packageName)
        val state = model.state
        if (state is IslandState.Idle || state is IslandState.Compact || state is IslandState.Split) rest()
    }

    private fun configure(event: IslandEvent.Configured) {
        val queue = model.queue.reordered(event.order)
        val next = model.copy(queue = queue, allowSplit = event.allowSplit, stacks = event.stacks, cards = event.cards)
        if (next == model) return
        model = next
        if (model.state is IslandState.Compact || model.state is IslandState.Split) rest()
    }

    // endregion

    // region Building blocks

    private fun rest() {
        model = model.copy(state = model.restingState(), autoExpandedId = null)
    }

    private val isFanned: Boolean get() = (model.state as? IslandState.Expanded)?.isFanned == true

    /** Whatever happened, an open card knows what else is going on. */
    private fun refreshOthers() {
        val state = model.state as? IslandState.Expanded ?: return
        val shown = state.mainActivity ?: return
        val next = model.opened(shown, state.isFanned)
        if (next != state) model = model.copy(state = next)
    }

    /** Several open cards stay open, unless the machine does this by itself. */
    private fun show(activity: LiveActivity, automatic: Boolean) {
        model = model.copy(
            state = model.opened(activity, isFanned && !automatic),
            autoExpandedId = activity.id.takeIf { automatic },
        )
    }

    /** Leaves a card for the next waiting alert, or for the resting state. */
    private fun leaveCard() {
        model = model.copy(autoExpandedId = null)
        endPeek()
    }

    private fun peek(alert: LiveActivity) {
        model = model.copy(
            state = IslandState.Peek(alert),
            // An older version of the same alert may have been waiting for its turn.
            waiting = model.waiting.filterNot { it.id == alert.id },
            autoExpandedId = null,
        )
        startPeekTimer(alert.peekDuration)
    }

    private fun endPeek() {
        val next = model.waiting.firstOrNull()
        if (next != null) {
            model = model.copy(waiting = model.waiting.drop(1))
            peek(next)
        } else {
            stopPeek()
            rest()
        }
    }

    private fun startPeekTimer(durationMs: Long) {
        model = model.copy(peekToken = model.peekToken + 1, peekHeld = false)
        effects += IslandEffect.StartPeekTimer(model.peekToken, durationMs)
    }

    private fun stopPeek() {
        if (model.state !is IslandState.Peek) return
        model = model.copy(peekToken = model.peekToken + 1, peekHeld = false)
        effects += IslandEffect.StopPeekTimer
    }

    /** Most important first, and first come first served within a tier. */
    private fun enqueue(alert: LiveActivity) {
        val order = model.queue.order
        model = model.copy(
            waiting = (model.waiting.filterNot { it.id == alert.id } + alert)
                .sortedBy { order.indexOf(it.tier) }
                .take(IslandMachine.MAX_WAITING_ALERTS),
        )
    }

    private fun play(cue: Cue) {
        effects += IslandEffect.Play(cue)
    }

    // endregion
}

private val LiveActivity.peekDuration: Long
    get() = (lifetime as? Lifetime.Brief)?.durationMs ?: IslandMachine.RELEASE_GRACE_MS

private fun IslandState.isCardFor(id: String): Boolean =
    this is IslandState.Expanded && (card as? Card.Activity)?.activity?.id == id

/** A reply is on its way: keep the card so the person sees whether it was sent. */
private fun IslandState.isDelivering(): Boolean {
    val content = mainActivity?.content as? ActivityContent.Message ?: return false
    return content.delivery != ActivityContent.Message.Delivery.NONE
}
