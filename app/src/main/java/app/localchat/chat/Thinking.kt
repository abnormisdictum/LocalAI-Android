package app.localchat.chat

/** The pair of tags a model wraps its thinking in, such as <think> and </think>. */
data class ThinkTags(val open: String, val close: String) {
    val isSet get() = open.isNotBlank() && close.isNotBlank()
}

/** A piece of a reply: thinking, or the answer itself. */
data class Part(val thinking: Boolean, val text: String)

/** Finds thinking that a model wrote inline in its reply, so it can be shown folded away. */
object Thinking {

    /** Tags that models commonly use, tried in this order when the user has set none. */
    val known = listOf(
        ThinkTags("<think>", "</think>"),
        ThinkTags("<thinking>", "</thinking>"),
        ThinkTags("<thought>", "</thought>"),
        ThinkTags("<reasoning>", "</reasoning>"),
        ThinkTags("<reflection>", "</reflection>"),
        ThinkTags("<|begin_of_thought|>", "<|end_of_thought|>"),
    )

    /** Splits [text] into answer and thinking parts, with the user's [tags] when set, otherwise with the first known pair found. */
    fun split(text: String, tags: ThinkTags): List<Part> =
        (tags.takeIf { it.isSet } ?: detect(text))
            ?.let { found -> parts(text, found, inside = startsInside(text, found)) }
            ?.map { it.copy(text = it.text.trim()) }
            ?.filter { it.text.isNotEmpty() }
            ?: listOf(Part(false, text))

    /** The first known pair whose opening or closing tag appears in [text]. */
    fun detect(text: String) = known.firstOrNull { text.contains(it.open, ignoreCase = true) || text.contains(it.close, ignoreCase = true) }

    /** True when a closing tag comes before any opening one: the template opened the thinking before the reply began. */
    private fun startsInside(text: String, tags: ThinkTags): Boolean {
        val close = text.indexOf(tags.close, ignoreCase = true)
        val open = text.indexOf(tags.open, ignoreCase = true)
        return close >= 0 && (open < 0 || close < open)
    }

    /** Cuts at each tag in turn; thinking that is still being written (no closing tag yet) runs to the end. */
    private fun parts(text: String, tags: ThinkTags, inside: Boolean): List<Part> {
        val tag = if (inside) tags.close else tags.open
        val at = text.indexOf(tag, ignoreCase = true)
        return if (at < 0) {
            listOf(Part(inside, text))
        } else {
            listOf(Part(inside, text.substring(0, at))) + parts(text.substring(at + tag.length), tags, !inside)
        }
    }
}
