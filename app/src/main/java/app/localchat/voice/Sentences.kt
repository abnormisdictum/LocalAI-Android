package app.localchat.voice

/** Cuts a reply that is still being written into sentences that can be spoken while the rest arrives. */
object Sentences {

    /** Where a sentence may end: after . ! ? or a line break, before a space. */
    private val end = Regex("""(?<=[.!?…])\s+|\n+""")

    /** The whole sentences in [text] that start at or after [from], and where the unfinished rest begins. */
    fun complete(text: String, from: Int): Pair<List<String>, Int> {
        val ends = end.findAll(text, from).map { it.range.last + 1 }.toList()
        val cuts = listOf(from) + ends
        return cuts.zipWithNext { a, b -> spoken(text.substring(a, b)) }.filter(String::isNotBlank) to (ends.lastOrNull() ?: from)
    }

    /** What is left to say at the end of a reply. */
    fun rest(text: String, from: Int): String = spoken(text.substring(from.coerceAtMost(text.length)))

    /** [text] without the Markdown marks, links and emoji that would be read out as symbols. */
    fun spoken(text: String): String = text
        .replace(Regex("""!?\[([^\]]*)]\([^)]*\)"""), "$1") // links and pictures: their words only
        .replace(Regex("""```[^`]*```"""), " ") // code blocks are for reading, not hearing
        .replace(Regex("""[*_`#>|~]+"""), "")
        .replace(Regex("""[\x{1F000}-\x{1FAFF}\x{2600}-\x{27BF}\x{2B00}-\x{2BFF}\x{E0020}-\x{E007F}\x{FE0F}\x{200D}]"""), "") // emoji and their joiners: a voice can't say them
        .replace(Regex("""^\s*[-+]\s+""", RegexOption.MULTILINE), "")
        .replace(Regex("""\s+"""), " ")
        .trim()
}
