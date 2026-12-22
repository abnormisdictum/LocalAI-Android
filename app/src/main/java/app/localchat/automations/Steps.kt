package app.localchat.automations

import app.localchat.core.objects
import app.localchat.core.text
import app.localchat.core.texts
import app.localchat.core.tr
import java.io.Serializable
import org.json.JSONArray
import org.json.JSONObject

/** What a step can do in this app, by the server's name for it. The other kinds are made on LocalAI's web page. */
enum class Job(val kind: String, private val words: String) {
    ASK("agent", "Ask an agent"), ONLY("filter", "Go on only if"), SEND("send", "Send a message"), TELL("inbox", "Tell my inbox");

    val label get() = tr(words)
}

/**
 * One step as its form holds it. [text] is what the agent is told, the message, or the words an answer
 * must have; [uses] are the earlier steps whose answers it is given. [asks]: the person agrees first.
 */
data class StepDraft(
    val id: String,
    val job: Job,
    val text: String = "",
    val uses: List<String> = emptyList(),
    val agentId: String = "",
    val place: Place = Place(),
    val asks: Boolean = false,
) : Serializable {
    /** What is missing; null when nothing is. */
    val problem
        get() = when (job) {
            Job.ASK -> tr("Choose the agent.").takeIf { agentId.isEmpty() } ?: tr("Say what the agent should do.").takeIf { text.isBlank() }
            Job.ONLY -> tr("Choose whose answer to look at.").takeIf { uses.isEmpty() } ?: tr("Say which words to look for.").takeIf { text.isBlank() }
            Job.SEND -> tr("Choose where to send it.").takeIf { place.channel.isEmpty() } ?: tr("Write the message.").takeIf { text.isBlank() && uses.isEmpty() }
            Job.TELL -> tr("Write the message.").takeIf { text.isBlank() && uses.isEmpty() }
        }
}

/**
 * Steps that run one after the other, to and from the server's graph of steps and links. A "then" link
 * joins each step to the next; what a step [StepDraft.uses] is a placeholder at the end of its text,
 * which another link fills.
 */
object Steps {
    /** What stands for the file that started the run, among the things a step can use. */
    const val FILE = "path"
    private const val START = "start"
    private const val ANSWER = "answer"
    private const val SENDS = "act.send"
    private const val APART = 312

    /** The steps of [flow]; null when it is more than a plain row of the kinds in [Job], which only the web page can change. */
    fun of(flow: JSONObject): List<StepDraft>? {
        val (starts, steps) = flow.objects("steps").partition { it.text("kind") == START }
        val drafts = steps.map { draft(it) ?: return null }
        val same = links(starts.singleOrNull()?.text("id") ?: return null, drafts).map { key(it) }.toSet()
        return drafts.takeIf { flow.objects("links").map { key(it) }.toSet() == same }
    }

    /** Where a link goes and what it fills; the name of the answer it takes is the agent's own matter. */
    private fun key(link: JSONObject) = listOf("from", "to", "input").map(link::text)

    private fun draft(step: JSONObject): StepDraft? {
        val config = step.optJSONObject("config") ?: JSONObject()
        val plain = StepDraft(step.getString("id"), Job.entries.find { it.kind == step.text("kind") } ?: return null, asks = step.has("ask"))
        if (step.has("each")) return null
        if (plain.job == Job.ONLY) {
            val test = config.objects("when").singleOrNull()?.takeIf { it.text("op") == "contains" } ?: return null
            return plain.copy(text = test.text("value"), uses = listOf(test.text("path")))
        }
        val parts = config.text(words(plain.job)).split("\n\n")
        val uses = parts.takeLastWhile(PLACEHOLDER::matches)
        return plain.copy(
            text = parts.dropLast(uses.size).joinToString("\n\n"),
            uses = uses.map { it.trim('{', '}') },
            agentId = config.text("agent"),
            place = Place(config.text("connection"), config.text("channel")),
        ).takeUnless { PLACEHOLDER.containsMatchIn(it.text) }
    }

    private val PLACEHOLDER = Regex("""\{[A-Za-z_]\w*\}""")

    /** Where a step of [job] keeps its text. */
    private fun words(job: Job) = when (job) { Job.ASK -> "instructions"; Job.TELL -> "message"; else -> "text" }

    /** A step of [job] at the end of [steps], given the answer of the agent before it. */
    fun next(steps: List<StepDraft>, job: Job): StepDraft {
        val id = generateSequence(1) { it + 1 }.map { "step$it" }.first { id -> steps.none { it.id == id } }
        return StepDraft(id, job, uses = listOfNotNull(steps.findLast { it.job == Job.ASK }?.id))
    }

    /** [steps] without what a step can't use: the answer of one that is gone or comes later. */
    fun tidy(steps: List<StepDraft>) = steps.mapIndexed { at, step ->
        val before = steps.take(at).map(StepDraft::id) + FILE
        if (before.containsAll(step.uses)) step else step.copy(uses = step.uses.filter(before::contains))
    }

    /**
     * What to save for [steps] of the automation [name], which the trigger [trigger] starts. What the form
     * doesn't show stays as it is in [before]. [gives] is the name of each agent's answer, where it has one.
     */
    fun body(steps: List<StepDraft>, name: String, trigger: String, gives: Map<String, String>, before: JSONObject? = null): JSONObject {
        val old = before?.objects("steps").orEmpty().associateBy { it.text("id") }
        val start = old.values.find { it.text("kind") == START } ?: JSONObject().put("id", START).put("kind", START).put("config_version", 1)
        val acts = before?.texts("acts").orEmpty() - SENDS + listOfNotNull(SENDS.takeIf { steps.any { it.job == Job.SEND } })
        val json = JSONObject().put("name", name).put("trigger_id", trigger)
        KEPT.forEach { if (before?.has(it) == true) json.put(it, before.get(it)) }
        return json.put("acts", JSONArray(acts))
            .put("steps", JSONArray(listOf(start) + steps.mapIndexed { at, step -> step(step, old[step.id], at + 1, name) }))
            .put("links", JSONArray(links(start.text("id"), steps) { id -> steps.find { it.id == id }?.let { gives[it.agentId] } ?: ANSWER }))
    }

    private val KEPT = listOf("description", "version", "project_id", "limits", "keep_details_seconds")

    private fun step(draft: StepDraft, old: JSONObject?, at: Int, name: String): JSONObject {
        val json = JSONObject((old ?: JSONObject().put("config_version", 1)).toString())
        val config = json.optJSONObject("config") ?: JSONObject()
        val text = (listOf(draft.text.trim()).filter(String::isNotEmpty) + draft.uses.map { "{$it}" }).joinToString("\n\n")
        when (draft.job) {
            Job.ONLY -> config.put("when", JSONArray(draft.uses.map { JSONObject().put("path", it).put("type", "text").put("op", "contains").put("value", draft.text.trim()).put("ignore_case", true) }))
            Job.ASK -> config.put("agent", draft.agentId)
            Job.SEND -> config.put("connection", draft.place.connection).put("channel", draft.place.channel)
            Job.TELL -> if (config.text("title").isEmpty()) config.put("title", name)
        }
        if (draft.job != Job.ONLY) config.put(words(draft.job), text)
        if (!draft.asks) json.remove("ask") else if (!json.has("ask")) json.put("ask", JSONObject().put("who", JSONArray(listOf("owner"))).put("wait_seconds", 14_400).put("if_no_answer", "skip").put("can_edit", true))
        return json.put("id", draft.id).put("kind", draft.job.kind).put("x", at * APART).put("y", 0).put("config", config)
    }

    /** The links of [steps] in a row after [start]; [answer] is what the answer of a step is called. */
    private fun links(start: String, steps: List<StepDraft>, answer: (String) -> String = { ANSWER }): List<JSONObject> {
        val row = (listOf(start) + steps.map(StepDraft::id)).zipWithNext { from, to -> JSONObject().put("from", from).put("to", to) }
        return row + steps.flatMap { step ->
            step.uses.map { used ->
                val file = used == FILE
                JSONObject().put("from", if (file) start else used).put("field", if (file) FILE else answer(used)).put("to", step.id).put("input", used)
            }
        }
    }
}
