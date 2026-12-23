package app.localchat.chat

import app.localchat.core.tr
import app.localchat.talk.Spoken

/** What a chat shows, in order: your messages, the model's answers, and the lines LocalAI adds by itself. */
sealed interface Turn {
    /** A message you sent (or one LocalAI sent for you, such as a sub-agent's report). */
    data class Asked(val line: Line) : Turn

    /**
     * One answer of the model and the [steps] that led to it: thoughts, tool calls, and words written
     * before a tool call that a later answer follows. Steps no answer followed (the turn stopped, or
     * failed) have no [answer]; [failures] say why it ended.
     */
    data class Answered(val steps: List<Line>, val answer: Line? = null, val failures: List<Line> = emptyList()) : Turn {
        /** Every line of it, in order. */
        val lines get() = steps + listOfNotNull(answer) + failures

        /** The files its tools made or changed that are still there, each once. */
        val made get() = lines.flatMap { it.made }.associate { it.path to it.gone }.filterValues { !it }.keys.toList()

        /** What copying it gives: its answer, or the last words it wrote when it has none. */
        val text get() = (answer ?: steps.lastOrNull { it.role == "assistant" })?.text.orEmpty()
    }

    /** A change LocalAI marks in the chat: the context compacted or cleared, the goal set or reached. */
    data class Marked(val line: Line) : Turn

    /** A message an add-on posted into the chat: not yours and not the model's. */
    data class Posted(val line: Line) : Turn
}

/**
 * Turns a transcript into what the chat shows, the way LocalAI's own web page reads it, and words the
 * steps of a reply for people.
 *
 * Every answer the model ends a turn with is shown. Words the model writes before a tool call in the
 * same turn are a step (a note on the way), as long as a later answer follows; words with no later
 * answer (the turn stopped after a tool) stay shown. Your messages and the lines LocalAI adds (an
 * add-on's message, a goal, a compacted or cleared context) end what came before them.
 */
object Replies {
    /** Lines that are steps of a reply and never end one. */
    private val stepRoles = setOf("reasoning", "tool", "failure")

    /**
     * Groups [lines] into what the chat shows; thinking written inside an answer with [tags] becomes a
     * step of it. [live] while the last reply is still being written: words a tool followed are then
     * a step even before the answer after them has come.
     */
    fun group(lines: List<Line>, tags: ThinkTags, live: Boolean = false): List<Turn> = buildList {
        val all = lines.flatMap { unfold(it, tags) }
        val notes = notes(all, live)
        var open = emptyList<Line>() // steps that no answer took yet
        fun close() {
            if (open.isNotEmpty()) add(answered(open, null))
            open = emptyList()
        }
        all.forEachIndexed { at, line ->
            when {
                line.role == "assistant" && at !in notes -> add(answered(open, line)).also { open = emptyList() }
                line.role == "assistant" || line.role in stepRoles -> open = open + line
                else -> {
                    close()
                    add(
                        when (line.role) {
                            "user" -> Turn.Asked(line)
                            "addon" -> Turn.Posted(line)
                            else -> Turn.Marked(line)
                        },
                    )
                }
            }
        }
        close()
    }

    /** An answer with the steps before it, failures apart. */
    private fun answered(lines: List<Line>, answer: Line?) = Turn.Answered(lines.filter { it.role != "failure" }, answer, lines.filter { it.role == "failure" })

    /**
     * The places of the words that are steps: read backwards, words are a step when a tool call of
     * their own turn comes after them and an answer comes after that (or the reply is [live]).
     */
    private fun notes(lines: List<Line>, live: Boolean): Set<Int> = buildSet {
        var tool: Int? = null // the turn of the next tool call after this line, until an answer
        var answered = live
        for (at in lines.indices.reversed()) {
            val line = lines[at]
            when {
                line.role == "tool" -> tool = line.turn
                line.role == "assistant" -> if (tool?.let { sameTurn(it, line.turn) } == true && answered) add(at) else {
                    answered = true
                    tool = null
                }
                line.role !in stepRoles -> {
                    tool = null
                    answered = false
                }
            }
        }
    }

    /** Whether two lines belong to one turn; a line whose turn isn't known could belong to either. */
    private fun sameTurn(a: Int, b: Int) = a == 0 || b == 0 || a == b

    /** What a marked line says, such as "Context cleared". */
    fun mark(line: Line): String = when (line.role) {
        "compacted" -> tr("Older messages summarised for the model")
        "cleared" -> tr("Context cleared: the model starts afresh from here")
        else -> when (line.mark) {
            "set", "replaced" -> tr("Goal: {}", line.text)
            "continue" -> tr("Going on with the goal")
            "paused" -> tr("Goal paused") + line.text.takeIf(String::isNotBlank)?.let { ": $it" }.orEmpty()
            "resumed" -> tr("Goal resumed")
            "done" -> tr("Goal reached") + line.text.takeIf(String::isNotBlank)?.let { ": $it" }.orEmpty()
            "blocked" -> tr("Goal blocked") + line.text.takeIf(String::isNotBlank)?.let { ": $it" }.orEmpty()
            "cleared" -> tr("Goal cleared")
            else -> line.text.ifBlank { tr("Goal changed") }
        }
    }

    /** A reply line as a thinking line for each piece of inline thinking, then the rest of its words, without the marker that ends a talk. */
    private fun unfold(line: Line, tags: ThinkTags): List<Line> {
        if (line.role != "assistant") return listOf(line)
        val parts = Thinking.split(line.text, tags)
        val words = Spoken.shown(parts.filterNot { it.thinking }.joinToString("\n\n") { it.text.trim() })
        return parts.filter { it.thinking }.map { line.copy(role = "reasoning", text = it.text) } +
            listOfNotNull(line.copy(text = words).takeIf { words.isNotBlank() })
    }

    /** The heading of a finished reply's steps, such as "Thought for 9s · used 2 tools". */
    fun heading(steps: List<Line>): String {
        val ms = steps.sumOf { it.ms }
        val thought = when {
            ms >= 1000 -> tr("Thought for {}", duration(ms))
            steps.any { it.role == "reasoning" } -> tr("Thought")
            else -> null
        }
        return listOfNotNull(thought, tools(steps)?.let { tr("used {}", it) })
            .joinToString(" · ").replaceFirstChar(Char::uppercase).ifEmpty { tr("Steps") }
    }

    /** What thinking took, in a word for a small button: "14s", or the heading when it took no time worth showing. */
    fun thought(steps: List<Line>) = steps.sumOf { it.ms }.takeIf { it >= 1000 }?.let(::duration) ?: heading(steps)

    /** The latest step in one line: the tool being used, or the newest words. */
    fun latest(step: Line, raw: Boolean) =
        if (step.role == "tool") tr("Using {}", name(ToolCall.of(step.text).name, raw))
        else step.text.lineSequence().lastOrNull { it.isNotBlank() }?.trim().orEmpty()

    /** A tool's name for people: "homeassistant__GetLiveContext" reads "Homeassistant · Get live context"; [raw] keeps it as the model saw it. */
    fun name(tool: String, raw: Boolean) =
        if (raw || ' ' in tool) tool else tool.split("__").filter(String::isNotEmpty).joinToString(" · ", transform = ::words)

    /** "9s", or "1m 20s" from a minute on. */
    fun duration(ms: Long) = ((ms + 500) / 1000).let { if (it < 60) "${it}s" else "${it / 60}m ${it % 60}s" }

    private fun tools(steps: List<Line>) = steps.count { it.role == "tool" }.takeIf { it > 0 }?.let { if (it == 1) tr("1 tool") else tr("{} tools", it) }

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
