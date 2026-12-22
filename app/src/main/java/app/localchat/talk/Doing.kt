package app.localchat.talk

import app.localchat.chat.Replies
import app.localchat.core.tr

/** What a talk is doing at the moment, so the person is never left guessing: said on the talk sheet, and by a soft tick. */
sealed interface Doing {
    data object Listening : Doing

    /** Turning what was said into text. */
    data object Hearing : Doing

    /** The model has the message, and hasn't written anything new yet. */
    data object Thinking : Doing

    /** The model runs [tool], named as it knows it. */
    data class Using(val tool: String) : Doing

    data object Writing : Doing

    /** The model's turn is over, but its sub-agents still work. */
    data object StillWorking : Doing

    /** The connection to the server dropped, and is being made again. */
    data object Reconnecting : Doing

    /** The voice is made for words that are already written. */
    data object Voicing : Doing

    data object Reading : Doing

    /** Whether the person can only wait: neither listened to nor read to. */
    val waits get() = this != Listening && this != Reading

    /** Whether how long it has taken so far is worth showing. */
    val timed get() = this == Thinking || this is Using || this == StillWorking

    val label get() = when (this) {
        Listening -> tr("Listening…")
        Hearing -> tr("Working out what you said…")
        Thinking, is Using -> tr("Thinking…")
        Writing -> tr("Writing…")
        StillWorking -> tr("Still working…")
        Reconnecting -> tr("Reconnecting…")
        Voicing -> tr("Getting the voice ready…")
        Reading -> tr("Reading aloud")
    }

    /** More about it, when there is more to say; [raw] names a tool as the model knows it. */
    fun detail(raw: Boolean) = when (this) {
        is Using -> tr("Using {}", Replies.name(tool, raw))
        Reconnecting -> tr("The connection to your server dropped")
        else -> null
    }

    companion object {
        /** What to show of what the [model] and the [voice] do at once: what is heard first, then the model's work. */
        fun of(model: Doing?, voice: Doing?) = voice.takeIf { it == Reading } ?: model ?: voice
    }
}
