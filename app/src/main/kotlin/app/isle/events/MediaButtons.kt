package app.isle.events

/** Finds previous, play/pause and next among the buttons of a media notification. Plain Kotlin. */
object MediaButtons {

    enum class Role { PREVIOUS, PLAY_PAUSE, NEXT }

    private val words = mapOf(
        Role.PREVIOUS to listOf("previous", "prev", "back", "rewind"),
        Role.PLAY_PAUSE to listOf("play", "pause", "resume"),
        Role.NEXT to listOf("next", "forward"),
    )

    /**
     * @param titles of all buttons, in order. They are in the phone's language, so words only settle it
     * when they happen to be English.
     * @param compact the ones shown when the notification is collapsed. By convention these are the three
     * that matter, in the order previous, play/pause, next.
     * @return positions in [titles]
     */
    fun find(titles: List<String>, compact: List<Int>): Map<Role, Int> {
        val named = HashMap<Role, Int>()
        titles.forEachIndexed { index, title ->
            val parts = title.lowercase().split(Regex("[^\\p{L}]+"))
            words.entries.firstOrNull { (_, any) -> any.any { it in parts } }?.let { named.putIfAbsent(it.key, index) }
        }
        if (Role.PLAY_PAUSE in named) return named

        val main = compact.filter { it in titles.indices }.ifEmpty {
            // Without a hint: three in the middle, as in "like, previous, pause, next, close".
            if (titles.size == 3 || titles.size == 5) (titles.size / 2).let { listOf(it - 1, it, it + 1) } else emptyList()
        }
        return when (main.size) {
            3 -> mapOf(Role.PREVIOUS to main[0], Role.PLAY_PAUSE to main[1], Role.NEXT to main[2])
            1 -> mapOf(Role.PLAY_PAUSE to main[0])
            else -> named
        }
    }
}
