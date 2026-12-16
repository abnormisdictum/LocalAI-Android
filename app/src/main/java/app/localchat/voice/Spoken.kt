package app.localchat.voice

/** A reply as it is said aloud. */
object Spoken {

    /** [reply] without the Markdown marks, links and emoji that a voice would read out as symbols. */
    fun text(reply: String): String = reply
        .replace(Regex("""!?\[([^\]]*)]\([^)]*\)"""), "$1") // links and pictures: their words only
        .replace(Regex("""```[^`]*```"""), " ") // code blocks are for reading, not hearing
        .replace(Regex("""[*_`#>|~]+"""), "")
        .replace(Regex("""[\x{1F000}-\x{1FAFF}\x{2600}-\x{27BF}\x{2B00}-\x{2BFF}\x{E0020}-\x{E007F}\x{FE0F}\x{200D}]"""), "") // emoji and their joiners: a voice can't say them
        .replace(Regex("""^\s*([-+]|\d+[.)])\s+""", RegexOption.MULTILINE), "") // list marks
        .lines().map { it.replace(Regex("""\s+"""), " ").trim() }.filter(String::isNotEmpty)
        .joinToString(" ") { if (it.last() in ENDS) it else "$it." } // a line of its own (a heading, a list item) ends with a pause

    private const val ENDS = ".!?:;,…"
}
