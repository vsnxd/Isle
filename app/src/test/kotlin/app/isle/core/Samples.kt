package app.isle.core

/** Short ways to write down activities in tests. */
internal fun activity(
    id: String,
    tier: ActivityTier = ActivityTier.NOTIFICATION,
    urgent: Boolean = false,
    postedAt: Long = 0L,
    content: ActivityContent = ActivityContent.Progress("title", "detail", fraction = null),
) = LiveActivity(id = id, tier = tier, content = content, urgent = urgent, postedAt = postedAt)

internal fun alert(id: String, tier: ActivityTier = ActivityTier.SYSTEM, durationMs: Long = 3_000L) =
    activity(id, tier).copy(lifetime = Lifetime.Brief(durationMs))

internal fun ringing(id: String = "call") = activity(id, ActivityTier.CALL, urgent = true)
