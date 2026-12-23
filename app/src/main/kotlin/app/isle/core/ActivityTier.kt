package app.isle.core

import kotlinx.serialization.Serializable

/**
 * How important a live activity is. Declared from most to least important, which is also the
 * default priority order. The user can rearrange it.
 */
@Serializable
enum class ActivityTier {
    CALL,
    TIMER,
    NAVIGATION,
    MEDIA,
    NOTIFICATION,
    SYSTEM,
    ;

    companion object {
        val DefaultOrder: List<ActivityTier> = entries.toList()

        /**
         * Repairs a stored order: drops duplicates and appends any tier that is missing, so a
         * setting saved by an older version can never lose an activity.
         */
        fun sanitise(order: List<ActivityTier>): List<ActivityTier> =
            (order + DefaultOrder).distinct()
    }
}
