package app.isle.events

/** How long alerts stay, in milliseconds. Reading a message takes longer than spotting a battery. */
object PeekTimes {
    const val MESSAGE = 5_000L
    const val SYSTEM = 2_800L
}
