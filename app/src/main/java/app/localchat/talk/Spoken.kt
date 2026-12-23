package app.localchat.talk

import app.localchat.ui.Maths

/** A reply as it is said aloud and shown, and whether it ends the talk. */
object Spoken {
    /** What a model writes at the very end of its goodbye when the person ends the talk (see [TalkSettings.DEFAULT_INSTRUCTIONS]). */
    const val END = "[[end]]"

    private val end = Regex(Regex.escape(END), RegexOption.IGNORE_CASE)

    /** [END] where a reply or a part of it (a paragraph) ends, and the start of one still being written at the very end. */
    private val closing = Regex("""\s*\[\[(end]][ \t.!]*(?=\s*\z|\s*\n\s*\n)|(e|en|end|end])?\z)""", RegexOption.IGNORE_CASE)

    /** [reply] as it is shown: without the [END] it closes with. One mentioned mid-sentence stays. */
    fun shown(reply: String) = reply.replace(closing, "")

    /** Whether [reply] ends the talk: [END] closes it, after any trailing space or punctuation, so a mention mid-reply doesn't. */
    fun ends(reply: String) = reply.trimEnd { it.isWhitespace() || it in ".!" }.endsWith(END, ignoreCase = true)

    /** [reply] without [END], its formulas in words, and without the Markdown marks, links and emoji that a voice would read out as symbols. */
    fun text(reply: String): String = Maths.spoken(reply)
        .replace(end, " ")
        .replace(Regex("""!?\[([^\]]*)]\([^)]*\)"""), "$1") // links and pictures: their words only
        .replace(Regex("""```[^`]*```"""), " ") // code blocks are for reading, not hearing
        .replace(Regex("""[*_`#>|~]+"""), "")
        .replace(Regex("""[\x{1F000}-\x{1FAFF}\x{2600}-\x{27BF}\x{2B00}-\x{2BFF}\x{E0020}-\x{E007F}\x{FE0F}\x{200D}]"""), "") // emoji and their joiners: a voice can't say them
        .replace(Regex("""^\s*([-+]|\d+[.)])\s+""", RegexOption.MULTILINE), "") // list marks
        .lines().map { it.replace(Regex("""\s+"""), " ").trim() }.filter(String::isNotEmpty)
        .joinToString(" ") { if (it.last() in ENDS) it else "$it." } // a line of its own (a heading, a list item) ends with a pause

    private const val ENDS = ".!?:;,…"
}
