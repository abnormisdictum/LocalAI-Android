package app.localchat.inbox

import app.localchat.AddonPost
import app.localchat.Chats
import app.localchat.Line
import app.localchat.ToolCall
import app.localchat.core.Body
import app.localchat.core.Http
import app.localchat.core.ServerError
import app.localchat.core.objects
import app.localchat.core.text
import java.time.ZoneId
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import org.json.JSONException
import org.json.JSONObject

/** A server call that answers an [Ask]. */
data class Call(val method: String, val path: String, val json: String = "{}")

/**
 * Something LocalAI waits on the person for, such as a change the model proposed or a command that
 * asks to run. [seq] is the transcript line it belongs to (0: the chat as a whole). While [open], it is
 * answered with [yes] or [no] (labelled [yesLabel], [noLabel]), or, for a question, with words sent
 * by [reply]. [web] when only LocalAI's own web page may answer it (the server accepts that answer
 * from a person's browser only). [voice] when a spoken yes or no may answer it; things only an
 * administrator may allow are tapped. Once answered, [outcome] says how. [chat] is the chat it came
 * from, when it is shown outside of it.
 */
data class Ask(
    val id: String,
    val title: String,
    val text: String,
    val seq: Long = 0,
    val open: Boolean = true,
    val outcome: String = "",
    val yes: Call? = null,
    val no: Call? = null,
    val yesLabel: String = "Allow",
    val noLabel: String = "Not now",
    val reply: Call? = null,
    val web: Boolean = false,
    val voice: Boolean = true,
    val chat: String = "",
) {
    /** How it is said aloud: what it is, and how to answer. */
    val spoken
        get() = "$title. $text " + when {
            web -> "This one needs your OK on LocalAI's web page."
            reply != null -> "Say your answer."
            else -> "Say yes or no."
        }
}

/**
 * What chat [id] waits on the person for, for its transcript [lines] and its record [chat] on the
 * server. LocalAI keeps it in several places: proposals the model made point at their record from a
 * tool line, an add-on's held write and its message's choices are in the transcript, and a command,
 * a network host or a sub-agent's question wait on the chat itself. Asks in [known] that were
 * answered already are kept as they are rather than read again. What this server doesn't have or
 * no longer keeps is left out; when the server can't be reached it fails, so that nothing that
 * waits looks as if it were gone.
 */
suspend fun Http.asks(id: String, lines: List<Line>, chat: JSONObject, known: List<Ask> = emptyList()): List<Ask> = coroutineScope {
    val settled = known.filterNot(Ask::open).associateBy(Ask::id)
    val hosts = async { orNone { hosts(id) } }
    val agents = async { orNone { subAgents(id) } }
    val proposals = lines.filter { it.seq > 0 }.map { line -> async { orNone { listOfNotNull(ofLine(line, settled)) } } }.awaitAll().flatten()
    proposals + listOfNotNull(command(id, chat)) + hosts.await() + agents.await()
}

/**
 * What waits for the person outside of any one chat: automations that ask before a step, then the
 * changes models proposed. A server that has neither gives none.
 */
suspend fun Http.asksOutsideChats(): List<Ask> = coroutineScope {
    val approvals = async { orNone { get("/api/chats/approvals").objects("approvals").map(::approval) } }
    val changes = async { orNone { list("$CHANGES?status=pending").map { change(it, it.getString("id")) } } }
    approvals.await() + changes.await()
}

/** The automations that models proposed and that still wait for the person. */
suspend fun Http.proposedAutomations(): List<Ask> = orNone { get(PROPOSALS).objects("triggers").map { trigger(it, "pending", 0) } }

/** Sends [call], the answer to an ask; [words] are the answer to a question. */
suspend fun Http.answer(call: Call, words: String? = null) {
    val json = JSONObject(call.json)
    words?.let { json.put("text", it) }
    call(call.method, call.path, Body.Json(json).takeIf { json.length() > 0 || call.method != "DELETE" }) {}
}

/** What [read] gives; nothing when the server refuses it, or answers something else than LocalAI does. */
private suspend fun <T> orNone(read: suspend () -> List<T>): List<T> = try {
    read()
} catch (refused: ServerError) {
    if (refused.code in REFUSED) emptyList() else throw refused
} catch (_: JSONException) {
    emptyList()
}

/** The feature is off, not the person's, or what was asked for is gone. */
private val REFUSED = setOf(400, 403, 404, 405, 409, 410)

/** Whether [heard] says yes; null when it says neither yes nor no. */
fun saysYes(heard: String): Boolean? {
    val words = heard.lowercase().replace(Regex("[^a-z ]"), " ").split(' ').filter(String::isNotEmpty)
    return when {
        words.isEmpty() || words.size > 4 -> null
        words.any { it in NO } -> false
        words.any { it in YES } -> true
        else -> null
    }
}

private val YES = setOf("yes", "yeah", "yep", "approve", "approved", "allow")
private val NO = setOf("no", "nope", "reject", "rejected", "deny")

private const val CHANGES = "/api/chats/changes"
private const val PROPOSALS = "/api/chats/triggers/proposals"
private const val EDITS = "/api/chats/triggers/changes"

/** A step of an automation that asks before it sends or deletes, with what it would do. */
private fun approval(json: JSONObject): Ask {
    val id = json.getString("id")
    val step = listOf("step_title", "tool", "step_id").map(json::text).firstOrNull(String::isNotBlank).orEmpty()
    val inputs = json.optJSONObject("inputs")?.let { all -> all.keys().asSequence().map { "$it: ${all.get(it)}" }.toList() }.orEmpty()
    val mine = json.optBoolean("can_answer", true)
    val path = Http.path("/api/chats/approvals", id)
    return Ask(
        id = "approval:$id",
        title = json.text("workflow_name").ifBlank { "An automation" } + ": " + step,
        text = (listOf(json.text("message")) + inputs).filter(String::isNotBlank).joinToString("\n"),
        yes = Call("POST", "$path/approve").takeIf { mine },
        no = Call("POST", "$path/reject").takeIf { mine },
        yesLabel = "Approve",
        noLabel = "Reject",
    )
}

private suspend fun Http.ofLine(line: Line, settled: Map<String, Ask>): Ask? {
    val key = line.card?.let { it.kind + ":" + it.id } ?: "line:${line.seq}"
    settled[key]?.let { return it }
    val card = line.card
    return when {
        card?.kind == "change_proposal" -> change(get(Http.path(CHANGES, card.id)), card.id, line.seq)
        card?.kind == "trigger_proposal" -> trigger(card.id, line.seq)
        card?.kind == "trigger_change" -> triggerChange(card.id, line.seq)
        line.role == "tool" -> heldWrite(line, key)
        line.role == "addon" -> line.post?.takeIf { it.actions.isNotEmpty() }?.let { choices(it, line.seq, key) }
        else -> null
    }
}

/** A change the model proposed: a note in memory, text for knowledge, a skill, a page... */
private fun change(json: JSONObject, id: String, seq: Long = 0): Ask {
    val kind = json.text("kind")
    val status = json.text("status")
    val words = json.text("summary").ifBlank { json.text("content").take(400) }
    val target = json.text("target").takeIf { it.isNotBlank() && kind in setOf("knowledge", "memory", "page", "skill") }
    val path = Http.path(CHANGES, id)
    return Ask(
        id = "change_proposal:$id",
        title = CHANGE_NAMES[kind] ?: "Make a change",
        text = listOfNotNull(words, target?.let { "Into: $it" }).joinToString("\n"),
        seq = seq,
        open = status == "pending",
        outcome = OUTCOMES[status] ?: status,
        yes = Call("POST", "$path/confirm"),
        no = Call("POST", "$path/dismiss"),
        // A place replies go to is the person's own to confirm, and risky text is read whole there first.
        web = kind == "delivery" || json.text("warning").isNotEmpty(),
        chat = json.optJSONObject("source")?.text("chat").orEmpty(),
    )
}

/** An automation the model proposed. */
private suspend fun Http.trigger(id: String, seq: Long): Ask {
    val json = get(Http.path(PROPOSALS, id))
    return trigger(json.optJSONObject("trigger") ?: JSONObject().put("id", id), json.text("state"), seq)
}

/** Its times are on this phone's clock when the model named none. */
private fun trigger(json: JSONObject, state: String, seq: Long): Ask {
    val id = json.getString("id")
    val path = Http.path(PROPOSALS, id)
    return Ask(
        id = "trigger_proposal:$id",
        title = "New automation",
        text = automation(json),
        seq = seq,
        open = state == "pending",
        outcome = OUTCOMES[state] ?: state,
        yes = Call("POST", "$path/confirm", JSONObject().put("time_zone", ZoneId.systemDefault().id).toString()),
        no = Call("DELETE", path),
    )
}

/** A change to an automation (or a reminder) that the model asked for. */
private suspend fun Http.triggerChange(id: String, seq: Long): Ask {
    val json = get(Http.path(EDITS, id))
    val path = Http.path(EDITS, id)
    val state = json.text("state")
    val removes = json.text("op") == "delete"
    return Ask(
        id = "trigger_change:$id",
        title = if (removes) "Remove an automation" else "Change an automation",
        text = automation(json.optJSONObject("after") ?: json.optJSONObject("before")),
        seq = seq,
        open = state == "pending",
        outcome = OUTCOMES[state] ?: state,
        yes = Call("POST", "$path/apply"),
        no = Call("DELETE", path),
    )
}

/** An automation in a line: its name, what it does and when. */
private fun automation(trigger: JSONObject?) = trigger?.let {
    listOf(it.text("name"), it.text("prompt").take(300), it.text("summary").ifBlank { it.text("schedule") }).filter(String::isNotBlank).joinToString("\n")
}.orEmpty()

/** An add-on change that its connection holds until the person confirms it (the tool's result says so). */
private suspend fun Http.heldWrite(line: Line, key: String): Ask? {
    val call = ToolCall.of(line.text)
    if (!call.name.startsWith("addon__")) return null
    val doc = runCatching { JSONObject(call.output) }.getOrNull()?.takeIf { it.text("kind") == "proposal" } ?: return null
    val id = doc.optJSONObject("proposal")?.text("id")?.takeIf(String::isNotBlank) ?: return null
    val state = get(Http.path("/api/addons/proposals", id)).text("state")
    return Ask(
        id = key,
        title = "Change by " + call.name.split("__").getOrElse(1) { "an add-on" },
        text = call.input,
        seq = line.seq,
        open = state == "pending",
        outcome = OUTCOMES[state] ?: state,
        web = true,
    )
}

/** An add-on's message with choices; only a person's browser may choose. */
private fun choices(post: AddonPost, seq: Long, key: String) = Ask(
    id = key,
    title = post.from.ifBlank { "An add-on" } + " asks you to choose",
    text = "Options: " + post.actions.joinToString(", "),
    seq = seq,
    open = post.open && post.chosen.isEmpty(),
    outcome = post.chosen.takeIf(String::isNotEmpty)?.let { "Chose $it" } ?: "Closed",
    web = true,
)

/** A command of the chat's built-in bash that waits to run on the server itself. */
private fun command(id: String, chat: JSONObject): Ask? {
    val consent = chat.optJSONObject("host_consent") ?: return null
    val card = consent.text("id").takeIf(String::isNotBlank) ?: return null
    val path = Chats.path(id, "/host-exec/consent")
    return Ask(
        id = "command:$card",
        title = "Run a command on the server",
        text = consent.text("command") + if (consent.optBoolean("job")) "\nAllowing it also allows what the model types into it later." else "",
        yes = Call("POST", path, JSONObject().put("id", card).put("decision", "once").toString()),
        no = Call("POST", path, JSONObject().put("id", card).put("decision", "deny").toString()),
        yesLabel = "Run once",
        noLabel = "Refuse",
        voice = false, // it runs with no isolation: an administrator taps it
    )
}

/** Network hosts that the chat's commands ask to reach. */
private suspend fun Http.hosts(id: String): List<Ask> {
    val path = Chats.path(id, "/egress/consent")
    return get(Chats.path(id, "/egress")).objects("cards")
        .filter { it.text("state") == "pending" }
        .map { card ->
            val host = card.text("host") + ":" + card.optInt("port")
            Ask(
                id = "host:" + card.text("id"),
                title = "Reach $host",
                text = "A command in this chat wants to connect to $host.",
                yes = Call("POST", path, JSONObject().put("id", card.text("id")).put("decision", "once").toString()),
                no = Call("POST", path, JSONObject().put("id", card.text("id")).put("decision", "deny").toString()),
                yesLabel = "Allow once",
                noLabel = "Deny",
                voice = !card.optBoolean("private"), // a host inside your network is an administrator's to allow
            )
        }
}

/** What the chat's sub-agents (jobs of saved agents) ask: questions answered here, changes on the web page. */
private suspend fun Http.subAgents(id: String): List<Ask> =
    get(Chats.path(id, "/agents")).objects("sub_agents").flatMap { agent ->
        val name = agent.text("title").ifBlank { "An agent" }
        val answer = Chats.path(id, "/agents/" + Http.encode(agent.text("id")) + "/answer")
        agent.optJSONObject("handover")?.objects("requests").orEmpty().filter { it.text("status") == "open" }.map { request ->
            val code = request.text("code")
            val question = request.text("kind") == "question"
            Ask(
                id = "agent:" + agent.text("id") + ":" + code,
                title = if (question) "$name asks" else "$name wants to change something",
                text = request.text("text") + request.text("connection").takeIf(String::isNotBlank)?.let { "\nOn: $it" }.orEmpty(),
                reply = Call("POST", answer, JSONObject().put("request", code).toString()).takeIf { question },
                web = !question,
            )
        }
    }

private val CHANGE_NAMES = mapOf(
    "knowledge" to "Add to knowledge",
    "memory" to "Save to memory",
    "profile" to "Change the agent's profile",
    "skill" to "Save a skill",
    "page" to "Save a page",
    "dashboard" to "Change the dashboard",
    "voice_profile" to "Change a voice profile",
    "plugin" to "Run a plugin action",
    "delivery" to "Change where answers are sent",
)

private val OUTCOMES = mapOf(
    "applied" to "Allowed",
    "accepted" to "Allowed",
    "confirmed" to "Allowed",
    "dismissed" to "Declined",
    "declined" to "Declined",
    "cancelled" to "Declined",
    "expired" to "Expired",
    "reverted" to "Undone",
    "undone" to "Undone",
    "stale" to "Out of date",
)
