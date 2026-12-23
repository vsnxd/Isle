package app.isle.events

import app.isle.core.LiveClock

/** Splits what navigation apps write into the pieces the island shows. */
object NavigationText {

    data class Reading(val distance: String, val instruction: String, val eta: String?)

    /** "350 m", "1,2 km", "0.3 mi", "1/4 mi", "½ mi", "500 ft", "2 км", "300米". */
    private val Distance = Regex(
        """^\s*((?:\d+[.,]?\d*(?:\s?/\s?\d+)?|[¼½¾])\s?(?:(?:$UNITS)(?![\p{L}\d])|(?:$UNITS_WITHOUT_SPACES)))""",
        RegexOption.IGNORE_CASE,
    )
    private val Separators = charArrayOf(' ', '\u00A0', '-', '–', '—', '·', '•', '|', ',', ':', '.')

    /** Null when nothing in the notification looks like a route. */
    fun read(title: String, text: String, subText: String, isNavigation: Boolean): Reading? {
        val lines = listOf(title, text).map(String::trim).filter(String::isNotEmpty)
        if (lines.isEmpty()) return null
        val holder = lines.indexOfFirst { Distance.find(it) != null }
        if (holder < 0 && !isNavigation) return null

        val match = lines.getOrNull(holder)?.let(Distance::find)
        val distance = match?.groupValues?.get(1)?.trim().orEmpty()
        val rest = match?.let { lines[holder].substring(it.range.last + 1).trim(*Separators) }.orEmpty()
        val others = lines.filterIndexed { index, _ -> index != holder }
        val instruction = (listOf(rest) + others).filter(String::isNotEmpty).distinct().joinToString(" · ")
        return Reading(
            distance = distance,
            instruction = instruction,
            eta = subText.trim().takeIf { line -> line.any(Char::isDigit) },
        )
    }

    private const val UNITS =
        "km|kilometres?|kilometers?|metres?|meters?|m|miles?|mi|mil|feet|ft|yards?|yds?|" +
            "км|метров|м|миль|ми|футов|фут"

    /** Languages that write the next word right after the unit. */
    private const val UNITS_WITHOUT_SPACES = "公里|公尺|米|英里|キロ|メートル|マイル|킬로미터|미터"
}

/** Recognises the buttons of phone apps that do not use Android's own call style. */
object CallButtons {

    enum class Role { ANSWER, DECLINE, HANG_UP }

    private val words = mapOf(
        Role.ANSWER to listOf("answer", "accept", "pick up"),
        Role.HANG_UP to listOf("hang up", "end call", "end", "leave", "disconnect"),
        Role.DECLINE to listOf("decline", "reject", "dismiss", "deny"),
    )

    /**
     * @param translated the system's own words for the three buttons in the phone's language.
     * @param color of the button text. Phone apps paint "answer" green and the others red.
     */
    fun roleOf(title: String, translated: Map<Role, String>, color: Int?, isRinging: Boolean): Role? {
        val plain = title.trim()
        if (plain.isEmpty()) return null
        translated.entries.firstOrNull { it.value.equals(plain, ignoreCase = true) }?.let { return it.key }
        words.entries.firstOrNull { entry -> entry.value.any { it.equals(plain, ignoreCase = true) } }?.let { return it.key }
        if (color == null) return null
        val red = color shr 16 and 0xFF
        val green = color shr 8 and 0xFF
        return when {
            green > red + COLOR_MARGIN -> Role.ANSWER
            red > green + COLOR_MARGIN -> if (isRinging) Role.DECLINE else Role.HANG_UP
            else -> null
        }
    }

    private const val COLOR_MARGIN = 40
}

/** Turns Android's chronometer into the island's clock. */
object Clocks {

    /**
     * Android shows whole seconds rounded down, while [LiveClock] rounds a countdown up so that it ends
     * on zero. Taking off almost a second makes both show the same number at the same time.
     */
    private const val COUNTDOWN_SHIFT_MS = 999L

    /** @param zeroElapsed the moment the chronometer reads zero, on the monotonic clock. */
    fun running(zeroElapsed: Long, countsDown: Boolean) =
        LiveClock(if (countsDown) zeroElapsed - COUNTDOWN_SHIFT_MS else zeroElapsed, countsDown)

    /** @param readAtElapsed when the app wrote the value down, usually the time of the notification. */
    fun paused(zeroElapsed: Long, countsDown: Boolean, readAtElapsed: Long): LiveClock {
        val value = if (countsDown) zeroElapsed - readAtElapsed - COUNTDOWN_SHIFT_MS else readAtElapsed - zeroElapsed
        return LiveClock(zeroElapsed, countsDown, frozenMs = value.coerceAtLeast(0L))
    }

    fun frozen(valueMs: Long, countsDown: Boolean) =
        LiveClock(0L, countsDown, frozenMs = valueMs.coerceAtLeast(0L))
}
