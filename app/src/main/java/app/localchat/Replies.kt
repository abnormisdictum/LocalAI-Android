package app.localchat

/** What a chat shows: your messages, each followed by the model's reply to it. */
sealed interface Turn {
    /** A message you sent. */
    data class Asked(val line: Line) : Turn

    /**
     * One reply, from every line the model wrote for it. The [answer] is the text written after its
     * last tool call; everything before it (thoughts, tool calls, words written on the way) is a [steps]
     * entry. A reply that ended before answering has no answer; [failures] say why it ended.
     */
    data class Answered(val lines: List<Line>) : Turn {
        val answer = lines.indexOfLast { it.role == "assistant" }.takeIf { it > lines.indexOfLast { line -> line.role == "tool" } }?.let(lines::get)
        val steps = lines.filter { it !== answer && it.role != "failure" }
        val failures = lines.filter { it.role == "failure" }

        /** What copying the reply gives: its answer, or the last words it wrote when it has none. */
        val text get() = (answer ?: steps.lastOrNull { it.role == "assistant" })?.text.orEmpty()
    }
}

/** Turns a transcript into what the chat shows, and words the steps of a reply for people. */
object Replies {

    /** Groups [lines] into your messages and the replies between them; thinking written inside a reply with [tags] becomes a step of it. */
    fun group(lines: List<Line>, tags: ThinkTags): List<Turn> = buildList {
        lines.flatMap { unfold(it, tags) }.forEach { line ->
            val reply = lastOrNull() as? Turn.Answered
            when {
                line.role == "user" -> add(Turn.Asked(line))
                reply != null -> set(lastIndex, Turn.Answered(reply.lines + line))
                else -> add(Turn.Answered(listOf(line)))
            }
        }
    }

    /** A reply line as a thinking line for each piece of inline thinking, then the rest of its words. */
    private fun unfold(line: Line, tags: ThinkTags): List<Line> {
        if (line.role != "assistant") return listOf(line)
        val parts = Thinking.split(line.text, tags)
        val words = parts.filterNot { it.thinking }.joinToString("\n\n") { it.text.trim() }
        return parts.filter { it.thinking }.map { line.copy(role = "reasoning", text = it.text) } +
            listOfNotNull(line.copy(text = words).takeIf { words.isNotBlank() })
    }

    /** The heading of a finished reply's steps, such as "Thought for 9s · used 2 tools". */
    fun heading(steps: List<Line>): String {
        val ms = steps.sumOf { it.ms }
        val thought = when {
            ms >= 1000 -> "Thought for " + duration(ms)
            steps.any { it.role == "reasoning" } -> "Thought"
            else -> null
        }
        return listOfNotNull(thought, tools(steps)?.let { "used $it" })
            .joinToString(" · ").replaceFirstChar(Char::uppercase).ifEmpty { "Steps" }
    }

    /** The heading while the reply is being written, such as "Thinking… · 1 tool so far". */
    fun working(steps: List<Line>) = listOfNotNull("Thinking…", tools(steps)?.let { "$it so far" }).joinToString(" · ")

    /** The latest step in one line: the tool being used, or the newest words. */
    fun latest(step: Line, raw: Boolean) =
        if (step.role == "tool") "Using " + name(ToolCall.of(step.text).name, raw)
        else step.text.lineSequence().lastOrNull { it.isNotBlank() }?.trim().orEmpty()

    /** A tool's name for people: "homeassistant__GetLiveContext" reads "Homeassistant · Get live context"; [raw] keeps it as the model saw it. */
    fun name(tool: String, raw: Boolean) =
        if (raw || ' ' in tool) tool else tool.split("__").filter(String::isNotEmpty).joinToString(" · ", transform = ::words)

    /** "9s", or "1m 20s" from a minute on. */
    fun duration(ms: Long) = ((ms + 500) / 1000).let { if (it < 60) "${it}s" else "${it / 60}m ${it % 60}s" }

    private fun tools(steps: List<Line>) = steps.count { it.role == "tool" }.takeIf { it > 0 }?.let { if (it == 1) "1 tool" else "$it tools" }

    /** "GetLiveContext" or "get_live-context" as "Get live context". */
    private fun words(name: String) = name
        .replace(Regex("([a-z0-9])([A-Z])"), "$1 $2")
        .replace(Regex("[_\\-.\\s]+"), " ")
        .trim().lowercase().replaceFirstChar(Char::uppercase)
}

/**
 * A tool call as the transcript keeps it ("name: what it was asked", then the result on the lines
 * after): [input] is the server's short summary of the arguments, [output] the start of the result.
 */
data class ToolCall(val name: String, val input: String, val output: String) {
    companion object {
        fun of(text: String) = text.substringBefore('\n').let { head ->
            ToolCall(head.substringBefore(": "), head.substringAfter(": ", "").trim(), text.substringAfter('\n', "").trim())
        }
    }
}
