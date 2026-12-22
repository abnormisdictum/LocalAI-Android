package app.localchat

import org.json.JSONArray
import org.json.JSONObject
import java.io.Serializable
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId

/**
 * A conversation kept on the server. [updated] is its last change as ISO-8601 text, when the server
 * says; [agentId] is set when it talks to a saved agent; [projectId] when it is in one of the person's
 * projects, and [pulled] the other projects it reads from; [origin] says what started it when that wasn't
 * the person (trigger, connector, job, page or addon); [running] while a reply is being written; [window] is the context window it runs with, in
 * tokens (0 when unknown, and in the chat list).
 */
data class Chat(
    val id: String,
    val title: String,
    val model: String,
    val updated: String = "",
    val agentId: String = "",
    val running: Boolean = false,
    val window: Int = 0,
    val projectId: String = "",
    val pulled: List<String> = emptyList(),
    val origin: String = "",
) {
    /** Started by an automation or another app rather than by the person. */
    val automated get() = origin.isNotEmpty() && origin != "person"
}

/**
 * One transcript line. [role] is user, assistant, reasoning, tool or failure, or a line LocalAI adds
 * to the chat by itself: addon (an add-on's message, [post]), goal (the chat's goal changed, [mark]
 * says how), compacted or cleared. [seq] is its place on the server (0 until saved there); [turn] the
 * model turn that wrote it (0 when unknown); [files] are what a user message carried; [ms] how long
 * the model thought, on a reasoning line the server timed. A tool line is "name: what it was asked",
 * then its result (see [ToolCall]); [call] is its call's id while it is streamed live, so its result
 * finds it; [card] the record its result points at, such as a change that waits for the person.
 */
data class Line(
    val role: String,
    val text: String,
    val seq: Long = 0,
    val files: List<Attached> = emptyList(),
    val ms: Long = 0,
    val call: String = "",
    val turn: Int = 0,
    val card: Card? = null,
    val post: AddonPost? = null,
    val mark: String = "",
    val made: List<Made> = emptyList(),
)

/** A record that a tool's result points at, as LocalAI names it: its [kind] (such as change_proposal) and [id]. */
data class Card(val kind: String, val id: String) {
    companion object {
        fun of(json: JSONObject?) = json?.let { Card(it.optString("kind"), it.optString("id")) }?.takeIf { it.kind.isNotEmpty() && it.id.isNotEmpty() }
    }
}

/** A file that a tool made or changed at [path] in the person's files, or deleted there ([gone]). */
data class Made(val path: String, val gone: Boolean = false) {
    companion object {
        /** The files on a tool result's card, without those the model only keeps for itself while working. */
        fun of(card: JSONObject?): List<Made> = when {
            card == null -> emptyList()
            card.optString("kind") == "files_change" -> listOf(card.optString("id").substringAfter(':', "")).filter { it.isNotEmpty() && card.optString("file_kind") != WORKING }.map { Made(it) }
            else -> Json.objects(card.optJSONArray("files")).filter { it.optString("kind") != WORKING }.map { Made(it.optString("path"), it.optString("op") == "deleted") }
        }

        private const val WORKING = "working"
    }
}

/** What an add-on's message offers: the labels of its [actions], whether one can still be chosen ([open]), and the one [chosen]. */
data class AddonPost(val from: String, val actions: List<String>, val open: Boolean, val chosen: String) {
    companion object {
        fun of(json: JSONObject?) = json?.let { addon ->
            val actions = Json.objects(addon.optJSONArray("actions"))
            AddonPost(
                from = addon.optString("id"),
                actions = actions.map { it.optString("label") },
                open = addon.optBoolean("open"),
                chosen = actions.firstOrNull { it.optString("token") == addon.optString("answered") }?.optString("label").orEmpty(),
            )
        }
    }
}

/** A file a message carried: [path] in the person's files on the server ("" until it is saved there); [missing] once deleted there. */
data class Attached(val name: String, val mime: String, val size: Long = 0, val path: String = "", val missing: Boolean = false)

/**
 * What the server did with a message: it [started] a turn, or the chat is busy and it waits as
 * [pendingId] for the running turn's next step, or for the chat's place in line for its agent ([waiting]).
 */
data class Sent(val started: Boolean, val pendingId: String = "", val waiting: Boolean = false)

/** Who a message is for, typed as a command: a [skill] by name, or a saved agent by id. */
data class Aim(val skill: String = "", val agent: String = "") {
    val fields get() = listOf("skill" to skill, "agent" to agent).filter { it.second.isNotEmpty() }.toMap()
}

/** A chat's own model settings; null or empty means the model's default. */
data class ChatSettings(
    val systemPrompt: String = "",
    val temperature: Double? = null,
    val topP: Double? = null,
    val topK: Int? = null,
    val reasoningEffort: String = "",
    val contextSize: Int = 0,
) : Serializable

/** The heading a chat goes under in the side panel, from when it last changed; "Recent" when the server gives no time. */
fun period(updated: String, today: LocalDate): String {
    val day = runCatching { OffsetDateTime.parse(updated).atZoneSameInstant(ZoneId.systemDefault()).toLocalDate() }.getOrNull() ?: return "Recent"
    return when {
        !day.isBefore(today) -> "Today"
        day == today.minusDays(1) -> "Yesterday"
        day.isAfter(today.minusDays(8)) -> "Previous 7 days"
        day.isAfter(today.minusDays(31)) -> "Previous 30 days"
        else -> "Older"
    }
}

/** Puts a finished tool call's result ([done], a tool line with its call's id) into the line its start made. */
fun List<Line>.finish(done: Line): List<Line> =
    indexOfLast { it.role == "tool" && it.call == done.call }.let { at -> if (at < 0) this + done else take(at) + done + drop(at + 1) }

/** Adds streamed text to the last line when it has the same role and [turn], or starts a new line. */
fun List<Line>.extend(role: String, text: String, turn: Int = 0): List<Line> =
    if (lastOrNull()?.let { it.role == role && it.turn == turn } == true) dropLast(1) + last().let { it.copy(text = it.text + text) } else this + Line(role, text, turn = turn)

/** The server's chats (/api/chats): the list, one chat's transcript, and every change to a chat. Live events are in ChatFeed.kt. */
object Chats {
    private const val BASE = "/api/chats"

    /** How a line about a browser step starts. */
    const val BROWSED = "Browser: "

    /**
     * Transcript roles the app reads; the sandbox's checkpoints and the lines only messaging chats
     * have (thread, hostnote) stay on the server.
     */
    private val shownRoles = setOf("user", "assistant", "reasoning", "tool", "failure", "addon", "goal", "compacted", "cleared")

    fun path(id: String, rest: String = "") = Api.path(BASE, id) + rest

    suspend fun list(config: ServerConfig) = conversations(config, "$BASE?kind=chat&limit=200")

    /** The chats of one of the person's projects, newest first. */
    suspend fun inProject(config: ServerConfig, projectId: String) = conversations(config, Api.path("$BASE/projects", projectId) + "/chats?limit=200")

    private suspend fun conversations(config: ServerConfig, path: String) = Json.objects(JSONObject(Api.get(config, path)).getJSONArray("conversations")).map(::chat)

    /** Starts a chat with [model], or with a saved agent (which brings its own model); in a project when [projectId] is given; with [switches] set. */
    suspend fun create(config: ServerConfig, agentId: String? = null, model: String = config.model, projectId: String? = null, switches: Switches = Switches()) = chat(
        JSONObject(
            Api.post(
                config, BASE,
                JSONObject().put("model", model).putOpt("agent_id", agentId).putOpt("project_id", projectId)
                    .putOpt("switches", switches.takeUnless(Switches::untouched)?.json()).toString(),
            ),
        ),
    )

    /** One chat, as the list shows it. */
    suspend fun get(config: ServerConfig, id: String) = chat(JSONObject(Api.get(config, path(id))))

    suspend fun delete(config: ServerConfig, id: String) = Api.delete(config, path(id))

    /** The whole transcript. The server gives it in pages of [PAGE] lines, oldest first. */
    suspend fun lines(config: ServerConfig, id: String): List<Line> {
        val all = mutableListOf<JSONObject>()
        do {
            val page = Json.objects(JSONObject(Api.get(config, path(id, "/messages?limit=$PAGE&after=${all.lastOrNull()?.optLong("seq") ?: 0}"))).getJSONArray("messages"))
            all += page
        } while (page.size == PAGE)
        return all.filter { it.getString("role") in shownRoles }.map(::line)
    }

    private const val PAGE = 1000

    /** One transcript line as the server keeps it. */
    fun line(json: JSONObject) = Line(
        role = json.getString("role"),
        text = json.optString("text"),
        seq = json.optLong("seq"),
        files = attached(json.optJSONArray("attachments")),
        ms = json.optLong("dur_ms"),
        turn = json.optInt("turn"),
        card = Card.of(json.optJSONObject("card")),
        made = Made.of(json.optJSONObject("card")),
        post = AddonPost.of(json.optJSONObject("addon")),
        mark = json.optString("goal_event"),
    )

    /** Sends a message to the chat's model, or to [aim]; with [files] as a form, which the server saves in the chat's folder. */
    suspend fun send(config: ServerConfig, id: String, text: String, files: List<Upload> = emptyList(), aim: Aim = Aim()): Sent {
        val fields = mapOf("text" to text) + aim.fields
        return sent(if (files.isEmpty()) Api.post(config, path(id, "/messages"), JSONObject(fields).toString()) else Api.form(config, path(id, "/messages"), "files", files, fields))
    }

    /** A server that doesn't say (an older one) has started the turn. */
    private fun sent(reply: String) = runCatching { JSONObject(reply) }.getOrDefault(JSONObject()).let {
        Sent(it.optBoolean("started", !it.has("pending_id")), it.optString("pending_id"), it.optBoolean("waiting"))
    }

    /** One of the person's files on the server, such as a photo sent in a chat. */
    suspend fun file(config: ServerConfig, path: String) = Api.bytes(config, "$BASE/files/content?path=" + Api.encode(path), limit = 25 shl 20)

    suspend fun stop(config: ServerConfig, id: String) = Api.post(config, path(id, "/stop"))

    suspend fun rename(config: ServerConfig, id: String, title: String) = Api.patch(config, path(id), JSONObject().put("title", title).toString())

    suspend fun switchModel(config: ServerConfig, id: String, model: String) = Api.patch(config, path(id), JSONObject().put("model", model).toString())

    suspend fun settings(config: ServerConfig, id: String) =
        JSONObject(Api.get(config, path(id))).optJSONObject("settings")?.let { json ->
            ChatSettings(
                systemPrompt = json.optString("system_prompt"),
                temperature = json.optDouble("temperature").takeUnless(Double::isNaN),
                topP = json.optDouble("top_p").takeUnless(Double::isNaN),
                topK = json.optInt("top_k", -1).takeIf { it >= 0 },
                reasoningEffort = json.optString("reasoning_effort"),
                contextSize = json.optInt("context_size"),
            )
        } ?: ChatSettings()

    suspend fun saveSettings(config: ServerConfig, id: String, settings: ChatSettings) = Api.patch(
        config, path(id),
        JSONObject().put(
            "settings",
            JSONObject()
                .put("system_prompt", settings.systemPrompt.takeIf(String::isNotBlank))
                .putOpt("temperature", settings.temperature)
                .putOpt("top_p", settings.topP)
                .putOpt("top_k", settings.topK)
                .put("reasoning_effort", settings.reasoningEffort.takeIf(String::isNotBlank))
                .put("context_size", settings.contextSize.takeIf { it > 0 }),
        ).toString(),
    )

    /** Replaces the text of one of your messages, drops everything after it, and runs the chat again from it. */
    suspend fun edit(config: ServerConfig, id: String, seq: Long, text: String) =
        Api.post(config, path(id, "/messages/$seq/edit"), JSONObject().put("text", text).toString())

    /** Copies the chat up to and including line [seq] (all of it when null) into a new chat; the original stays as it is. */
    suspend fun fork(config: ServerConfig, id: String, seq: Long?): Chat =
        chat(JSONObject(Api.post(config, path(id, "/fork"), JSONObject().putOpt("from_seq", seq).toString())))

    /** Asks for the last reply again. */
    suspend fun regenerate(config: ServerConfig, id: String) = Api.post(config, path(id, "/regenerate"))

    /** Forgets the conversation so far; the chat itself stays. */
    suspend fun clear(config: ServerConfig, id: String) = Api.post(config, path(id, "/clear"))

    /** Shortens what the model reads into a summary so longer chats fit it; gives the context's size in tokens before and after. */
    suspend fun compact(config: ServerConfig, id: String) = JSONObject(Api.post(config, path(id, "/compact"))).let { it.optInt("before") to it.optInt("after") }

    /**
     * Saves lines written on the phone (a browser conversation) for [chat]. The server has no "add
     * messages" call, only an import that makes a new chat. So a chat that loses nothing by it
     * ([copies]) is imported again with the lines at its end, in place of the old one; any other stays
     * as it is, and the lines become a chat of their own beside it. Returns the chat that has the lines.
     * If a step after the import fails, both chats stay: a spare copy, never a loss.
     */
    suspend fun saveLines(config: ServerConfig, chat: Chat, lines: List<Line>, at: String): Chat {
        val now = get(config, chat.id)
        val whole = copies(now, lines(config, chat.id))
        val export = JSONObject(Api.get(config, path(chat.id, "/export?format=json")))
        val file = appended(if (whole) export else beside(export, at), lines, at)
        val saved = chat(JSONObject(Api.post(config, "$BASE/import", JSONObject().put("chat", file).put("model", now.model.ifBlank { chat.model }).toString())))
        runCatching {
            if (now.projectId.isNotEmpty()) Projects.move(config, saved.id, now.projectId)
            if (whole) delete(config, chat.id)
        }
        return saved.copy(title = saved.title.ifBlank { file.optString("title") }, model = saved.model.ifBlank { chat.model }, updated = at, projectId = now.projectId)
    }

    /** Whether an exported copy of [chat] with these [lines] is as good as the chat: only words and browser steps, and no agent or other link. */
    fun copies(chat: Chat, lines: List<Line>) = chat.agentId.isEmpty() && chat.pulled.isEmpty() && !chat.automated && lines.all { line ->
        line.files.isEmpty() && line.card == null && (line.role in setOf("user", "assistant", "reasoning") || (line.role == "tool" && line.text.startsWith(BROWSED)))
    }

    /** An empty chat file named after the exported one, with its settings, for what was said while browsing. */
    private fun beside(export: JSONObject, at: String) = JSONObject(export.toString())
        .put("title", export.optString("title").ifBlank { "New chat" } + " (browser)")
        .put("created", at).put("updated", at).put("messages", JSONArray())

    /** The exported chat with [lines] added at its end, each stamped with [at]. */
    fun appended(export: JSONObject, lines: List<Line>, at: String): JSONObject = JSONObject(export.toString()).apply {
        val messages = optJSONArray("messages") ?: JSONArray().also { put("messages", it) }
        lines.forEach { messages.put(JSONObject().put("role", it.role).put("text", it.text).put("at", at)) }
    }

    fun attached(files: JSONArray?) = Json.objects(files).map {
        Attached(it.optString("name"), it.optString("mime"), it.optLong("size"), it.optString("path"), it.optBoolean("missing"))
    }

    /** A chat as the server's lists and records give it. */
    fun chat(json: JSONObject) = Chat(
        id = json.getString("id"),
        title = json.optString("title"),
        model = json.optString("model"),
        updated = json.optString("updated").ifBlank { json.optString("created") },
        agentId = json.optString("agent_id"),
        running = json.optBoolean("running"),
        window = json.optJSONObject("harness")?.optInt("window") ?: 0,
        projectId = json.optString("project_id"),
        pulled = Json.strings(json.optJSONArray("pulled_projects")),
        origin = json.optString("origin"),
    )
}
