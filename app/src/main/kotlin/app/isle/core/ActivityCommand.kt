package app.isle.core

/** Something the person asked an activity to do. Its source knows how. */
sealed interface ActivityCommand {
    data object Open : ActivityCommand
    data object PlayPause : ActivityCommand
    data object SkipNext : ActivityCommand
    data object SkipPrevious : ActivityCommand
    data class SeekTo(val positionMs: Long) : ActivityCommand
    data object Answer : ActivityCommand
    data object Decline : ActivityCommand
    data object HangUp : ActivityCommand

    /** Presses the notification button with this [ActionLabel.index]. */
    data class Press(val index: Int) : ActivityCommand
    data class Reply(val text: String) : ActivityCommand

    /** Removes the notification behind the activity. */
    data object Clear : ActivityCommand
}
