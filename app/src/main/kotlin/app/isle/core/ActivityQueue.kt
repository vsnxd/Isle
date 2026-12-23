package app.isle.core

/**
 * Immutable priority queue of ongoing activities.
 *
 * Order: urgent first, then the user's tier order, then the most recent, then id so that the result
 * never depends on arrival order.
 */
class ActivityQueue private constructor(
    private val sorted: List<LiveActivity>,
    val order: List<ActivityTier>,
) {
    constructor(order: List<ActivityTier> = ActivityTier.DefaultOrder) :
        this(emptyList(), ActivityTier.sanitise(order))

    private val comparator: Comparator<LiveActivity> = comparatorFor(order)

    val items: List<LiveActivity> get() = sorted
    val size: Int get() = sorted.size

    operator fun get(id: String): LiveActivity? = sorted.firstOrNull { it.id == id }

    operator fun contains(id: String): Boolean = get(id) != null

    /**
     * Adds or updates. An update keeps the original [LiveActivity.postedAt], otherwise a music app
     * that refreshes its notification every second would keep jumping ahead of its peers.
     */
    fun upsert(activity: LiveActivity): ActivityQueue {
        val existing = get(activity.id)
        val entry = if (existing == null) activity else activity.copy(postedAt = existing.postedAt)
        val next = sorted.filterTo(ArrayList(sorted.size + 1)) { it.id != activity.id }
        val position = next.binarySearch(entry, comparator).let { if (it < 0) -it - 1 else it }
        next.add(position, entry)
        return ActivityQueue(next, order)
    }

    fun remove(id: String): ActivityQueue =
        if (id in this) ActivityQueue(sorted.filterNot { it.id == id }, order) else this

    fun reordered(newOrder: List<ActivityTier>): ActivityQueue {
        val clean = ActivityTier.sanitise(newOrder)
        if (clean == order) return this
        return ActivityQueue(sorted.sortedWith(comparatorFor(clean)), clean)
    }

    /** True when [a] should be shown ahead of [b] on importance alone, ignoring recency. */
    fun outranks(a: LiveActivity, b: LiveActivity): Boolean {
        if (a.urgent != b.urgent) return a.urgent
        return order.indexOf(a.tier) < order.indexOf(b.tier)
    }

    override fun equals(other: Any?): Boolean =
        other is ActivityQueue && other.sorted == sorted && other.order == order

    override fun hashCode(): Int = 31 * sorted.hashCode() + order.hashCode()

    override fun toString(): String = "ActivityQueue(${sorted.joinToString { it.id }})"

    companion object {
        fun comparatorFor(order: List<ActivityTier>): Comparator<LiveActivity> {
            val rank = IntArray(ActivityTier.entries.size)
            order.forEachIndexed { index, tier -> rank[tier.ordinal] = index }
            return compareByDescending<LiveActivity> { it.urgent }
                .thenBy { rank[it.tier.ordinal] }
                .thenByDescending { it.postedAt }
                .thenBy { it.id }
        }
    }
}
