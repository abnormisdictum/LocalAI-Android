package app.localchat

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import org.json.JSONArray
import org.json.JSONObject
import java.time.ZoneId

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
 * Everything a chat waits on the person for, read from the server, and how each is answered. LocalAI
 * keeps them in several places: proposals the model made point at their record from a tool line
 * (change, trigger), an add-on's held write and its message's choices are in the transcript, and a
 * command, a network host or a sub-agent's question wait on the chat itself.
 */
object Asks {
    /**
     * What chat [id] waits on, for its transcript [lines]. Asks in [known] that were answered already
     * are kept as they are rather than read again; one that can't be read is left out.
     */
    suspend fun of(config: ServerConfig, id: String, lines: List<Line>, known: List<Ask> = emptyList()): List<Ask> = coroutineScope {
        val settled = known.filterNot(Ask::open).associateBy(Ask::id)
        val fromLines = lines.filter { it.seq > 0 }.map { line -> async { runCatching { forLine(config, line, settled) }.getOrNull() } }
        val command = async { runCatching { listOfNotNull(command(config, id)) }.getOrDefault(emptyList()) }
        val hosts = async { runCatching { hosts(config, id) }.getOrDefault(emptyList()) }
        val agents = async { runCatching { subAgents(config, id) }.getOrDefault(emptyList()) }
        fromLines.awaitAll().filterNotNull() + command.await() + hosts.await() + agents.await()
    }

    /**
     * What waits for the person outside of any one chat: automations that ask before a step, then the
     * changes models proposed. A server that has neither gives none.
     */
    suspend fun waiting(config: ServerConfig): List<Ask> = coroutineScope {
        val approvals = async { list(config, "/api/chats/approvals", "approvals").map(::approval) }
        val changes = async { list(config, "/api/chats/changes?status=pending", "changes").map { it.getString("id").let { id -> change(it, id, 0, "change_proposal:$id") } } }
        approvals.await() + changes.await()
    }

    /** The objects under [name]; none when the server refuses, because the feature is off or not the person's. */
    private suspend fun list(config: ServerConfig, path: String, name: String): List<JSONObject> {
        val text = try { Api.get(config, path) } catch (refused: ServerError) { if (refused.code in REFUSED) return emptyList() else throw refused }
        return if (text.trimStart().startsWith("[")) Json.objects(JSONArray(text)) else Json.objects(JSONObject(text).optJSONArray(name))
    }

    private val REFUSED = setOf(403, 404, 409)

    /** A step of an automation that asks before it sends or deletes, with what it would do. */
    fun approval(json: JSONObject): Ask {
        val id = json.getString("id")
        val step = listOf("step_title", "tool", "step_id").map(json::optString).firstOrNull(String::isNotBlank).orEmpty()
        val inputs = json.optJSONObject("inputs")?.let { all -> all.keys().asSequence().map { "$it: ${all.get(it)}" }.toList() }.orEmpty()
        val mine = json.optBoolean("can_answer", true)
        val path = Api.path("/api/chats/approvals", id)
        return Ask(
            id = "approval:$id",
            title = json.optString("workflow_name").ifBlank { "An automation" } + ": " + step,
            text = (listOf(json.optString("message")) + inputs).filter(String::isNotBlank).joinToString("\n"),
            yes = Call("POST", "$path/approve").takeIf { mine },
            no = Call("POST", "$path/reject").takeIf { mine },
            yesLabel = "Approve",
            noLabel = "Reject",
        )
    }

    /** Sends [call], the answer to an ask; [words] are the answer to a question. */
    suspend fun answer(config: ServerConfig, call: Call, words: String? = null) {
        val json = words?.let { JSONObject(call.json).put("text", it).toString() } ?: call.json
        if (call.method == "DELETE") Api.delete(config, call.path) else Api.post(config, call.path, json)
    }

    /** Where a person answers chat [id]'s asks on LocalAI's own web page. */
    fun webPage(config: ServerConfig, id: String) = Api.endpoint(config.baseUrl, Api.path("/app/chats", id)).toString()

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

    private suspend fun forLine(config: ServerConfig, line: Line, settled: Map<String, Ask>): Ask? {
        val key = line.card?.let { it.kind + ":" + it.id } ?: "line:${line.seq}"
        settled[key]?.let { return it }
        val card = line.card
        return when {
            card?.kind == "change_proposal" -> change(config, card.id, line.seq, key)
            card?.kind == "trigger_proposal" -> trigger(config, card.id, line.seq, key)
            card?.kind == "trigger_change" -> triggerChange(config, card.id, line.seq, key)
            line.role == "tool" -> heldWrite(config, line, key)
            line.role == "addon" -> line.post?.takeIf { it.actions.isNotEmpty() }?.let { choices(it, line.seq, key) }
            else -> null
        }
    }

    /** A change the model proposed: a note in memory, text for knowledge, a skill, a page... */
    private suspend fun change(config: ServerConfig, id: String, seq: Long, key: String) = change(JSONObject(Api.get(config, Api.path("/api/chats/changes", id))), id, seq, key)

    private fun change(json: JSONObject, id: String, seq: Long, key: String): Ask {
        val kind = json.optString("kind")
        val status = json.optString("status")
        val words = json.optString("summary").ifBlank { json.optString("content").take(400) }
        val target = json.optString("target").takeIf { it.isNotBlank() && kind in setOf("knowledge", "memory", "page", "skill") }
        val path = Api.path("/api/chats/changes", id)
        return Ask(
            id = key,
            title = CHANGES[kind] ?: "Make a change",
            text = listOfNotNull(words, target?.let { "Into: $it" }).joinToString("\n"),
            seq = seq,
            open = status == "pending",
            outcome = OUTCOMES[status] ?: status,
            yes = Call("POST", "$path/confirm"),
            no = Call("POST", "$path/dismiss"),
            // A place replies go to is the person's own to confirm, and risky text is read whole there first.
            web = kind == "delivery" || json.optString("warning").isNotEmpty(),
            chat = json.optJSONObject("source")?.optString("chat").orEmpty(),
        )
    }

    /** The automations that models proposed and that still wait for the person. */
    suspend fun automations(config: ServerConfig): List<Ask> = list(config, "/api/chats/triggers/proposals", "triggers").map { trigger(it, "pending", 0, "trigger_proposal:" + it.getString("id")) }

    /** An automation the model proposed. */
    private suspend fun trigger(config: ServerConfig, id: String, seq: Long, key: String): Ask {
        val json = JSONObject(Api.get(config, Api.path("/api/chats/triggers/proposals", id)))
        return trigger(json.optJSONObject("trigger") ?: JSONObject().put("id", id), json.optString("state"), seq, key)
    }

    /** Its times are on this phone's clock when the model named none. */
    private fun trigger(json: JSONObject, state: String, seq: Long, key: String): Ask {
        val path = Api.path("/api/chats/triggers/proposals", json.getString("id"))
        return Ask(
            id = key,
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
    private suspend fun triggerChange(config: ServerConfig, id: String, seq: Long, key: String): Ask {
        val json = JSONObject(Api.get(config, Api.path("/api/chats/triggers/changes", id)))
        val path = Api.path("/api/chats/triggers/changes", id)
        val state = json.optString("state")
        val removes = json.optString("op") == "delete"
        return Ask(
            id = key,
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
        listOf(it.optString("name"), it.optString("prompt").take(300), it.optString("summary").ifBlank { it.optString("schedule") }).filter(String::isNotBlank).joinToString("\n")
    }.orEmpty()

    /** An add-on change that its connection holds until the person confirms it (the tool's result says so). */
    private suspend fun heldWrite(config: ServerConfig, line: Line, key: String): Ask? {
        val call = ToolCall.of(line.text)
        if (!call.name.startsWith("addon__")) return null
        val doc = runCatching { JSONObject(call.output) }.getOrNull()?.takeIf { it.optString("kind") == "proposal" } ?: return null
        val id = doc.optJSONObject("proposal")?.optString("id")?.takeIf(String::isNotBlank) ?: return null
        val state = JSONObject(Api.get(config, Api.path("/api/addons/proposals", id))).optString("state")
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
    private suspend fun command(config: ServerConfig, id: String): Ask? {
        val consent = JSONObject(Api.get(config, Chats.path(id))).optJSONObject("host_consent") ?: return null
        val card = consent.optString("id").takeIf(String::isNotBlank) ?: return null
        val path = Chats.path(id, "/host-exec/consent")
        return Ask(
            id = "command:$card",
            title = "Run a command on the server",
            text = consent.optString("command") + if (consent.optBoolean("job")) "\nAllowing it also allows what the model types into it later." else "",
            yes = Call("POST", path, JSONObject().put("id", card).put("decision", "once").toString()),
            no = Call("POST", path, JSONObject().put("id", card).put("decision", "deny").toString()),
            yesLabel = "Run once",
            noLabel = "Refuse",
            voice = false, // it runs with no isolation: an administrator taps it
        )
    }

    /** Network hosts that the chat's commands ask to reach. */
    private suspend fun hosts(config: ServerConfig, id: String): List<Ask> {
        val path = Chats.path(id, "/egress/consent")
        return Json.objects(JSONObject(Api.get(config, Chats.path(id, "/egress"))).optJSONArray("cards"))
            .filter { it.optString("state") == "pending" }
            .map { card ->
                val host = card.optString("host") + ":" + card.optInt("port")
                Ask(
                    id = "host:" + card.optString("id"),
                    title = "Reach $host",
                    text = "A command in this chat wants to connect to $host.",
                    yes = Call("POST", path, JSONObject().put("id", card.optString("id")).put("decision", "once").toString()),
                    no = Call("POST", path, JSONObject().put("id", card.optString("id")).put("decision", "deny").toString()),
                    yesLabel = "Allow once",
                    noLabel = "Deny",
                    voice = !card.optBoolean("private"), // a host inside your network is an administrator's to allow
                )
            }
    }

    /** What the chat's sub-agents (jobs of saved agents) ask: questions answered here, changes on the web page. */
    private suspend fun subAgents(config: ServerConfig, id: String): List<Ask> =
        Json.objects(JSONObject(Api.get(config, Chats.path(id, "/agents"))).optJSONArray("sub_agents")).flatMap { agent ->
            val name = agent.optString("title").ifBlank { "An agent" }
            val answer = Chats.path(id, "/agents/" + Api.encode(agent.optString("id")) + "/answer")
            Json.objects(agent.optJSONObject("handover")?.optJSONArray("requests")).filter { it.optString("status") == "open" }.map { request ->
                val code = request.optString("code")
                val question = request.optString("kind") == "question"
                Ask(
                    id = "agent:" + agent.optString("id") + ":" + code,
                    title = if (question) "$name asks" else "$name wants to change something",
                    text = request.optString("text") + request.optString("connection").takeIf(String::isNotBlank)?.let { "\nOn: $it" }.orEmpty(),
                    reply = Call("POST", answer, JSONObject().put("request", code).toString()).takeIf { question },
                    web = !question,
                )
            }
        }

    private val CHANGES = mapOf(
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
}
