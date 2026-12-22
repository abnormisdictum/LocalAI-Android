package app.localchat.chat

/**
 * A reply to an earlier message. The server keeps no link between messages, so the reply carries
 * the words it answers as a Markdown quote at its start, which the model and the web UI both read as
 * a quote: [quote] is those words, cut to [Quotes.MAX] characters. [from] is the saved line a new
 * chat is copied up to when the reply [branch]es; [later] says whether anything came after that line.
 */
data class Reply(val quote: String, val from: Long, val later: Boolean, val branch: Boolean = later)

/** Writes a quote into a message and reads it back out. */
object Quotes {
    /** The most characters of a message a reply quotes. */
    const val MAX = 300

    /** [text] on one line, cut to [MAX] characters with an ellipsis. */
    fun excerpt(text: String): String {
        val flat = text.trim().replace(Regex("\\s+"), " ")
        return if (flat.length <= MAX) flat else flat.take(MAX - 1).trimEnd() + "…"
    }

    /** The message the server gets: the quote, then the person's words. */
    fun join(quote: String, text: String) = "> $quote\n\n$text"

    /** A message's quote and its own words; the quote is null when the message doesn't open with one followed by words. */
    fun split(text: String): Pair<String?, String> {
        val head = text.substringBefore("\n\n")
        val words = text.substringAfter("\n\n", "")
        val lines = head.lines()
        if (words.isBlank() || !lines.all { it.startsWith(">") }) return null to text
        return lines.joinToString(" ") { it.removePrefix(">").trim() }.trim() to words
    }

    /** Whether [text] is the message [quote] was taken from. */
    fun matches(quote: String, text: String) = excerpt(text).startsWith(quote.removeSuffix("…"))
}
