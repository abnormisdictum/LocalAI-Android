package app.localchat.chat

import app.localchat.core.Http
import app.localchat.core.Upload
import app.localchat.core.all
import app.localchat.core.objects
import app.localchat.core.text
import app.localchat.core.texts
import app.localchat.core.tr
import app.localchat.files.Parcel
import app.localchat.projects.Projects
import app.localchat.projects.chats
import java.io.Serializable
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * A conversation kept on the server. [updated] is its last change as ISO-8601 text, when the server
 * says; [agentId] is set when it talks to a saved agent; [projectId] when it is in one of the person's
 * projects, and [pulled] the other projects it reads from; [origin] says what started it when that wasn't
 * the person (trigger, connector, job, page or addon), and [originId] which one; [running] while a reply is being written; [window] is the context window it runs with, in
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
    val originId: String = "",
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
        fun of(json: JSONObject?) = json?.let { Card(it.text("kind"), it.text("id")) }?.takeIf { it.kind.isNotEmpty() && it.id.isNotEmpty() }
    }
}

/** A file that a tool made or changed at [path] in the person's files, or deleted there ([gone]). */
data class Made(val path: String, val gone: Boolean = false) {
    companion object {
        /** The files on a tool result's card, without those the model only keeps for itself while working. */
        fun of(card: JSONObject?): List<Made> = when {
            card == null -> emptyList()
            card.text("kind") == "files_change" -> listOf(card.text("id").substringAfter(':', "")).filter { it.isNotEmpty() && card.text("file_kind") != WORKING }.map { Made(it) }
            else -> card.objects("files").filter { it.text("kind") != WORKING }.map { Made(it.text("path"), it.text("op") == "deleted") }
        }

        private const val WORKING = "working"
    }
}

/** What an add-on's message offers: the labels of its [actions], whether one can still be chosen ([open]), and the one [chosen]. */
data class AddonPost(val from: String, val actions: List<String>, val open: Boolean, val chosen: String) {
    companion object {
        fun of(json: JSONObject?) = json?.let { addon ->
            val actions = addon.objects("actions")
            AddonPost(
                from = addon.text("id"),
                actions = actions.map { it.text("label") },
                open = addon.optBoolean("open"),
                chosen = actions.firstOrNull { it.text("token") == addon.text("answered") }?.text("label").orEmpty(),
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
    val day = runCatching { OffsetDateTime.parse(updated).atZoneSameInstant(ZoneId.systemDefault()).toLocalDate() }.getOrNull() ?: return tr("Recent")
    return when {
        !day.isBefore(today) -> tr("Today")
        day == today.minusDays(1) -> tr("Yesterday")
        day.isAfter(today.minusDays(8)) -> tr("Previous 7 days")
        day.isAfter(today.minusDays(31)) -> tr("Previous 30 days")
        else -> tr("Older")
    }
}

/**
 * When a chat last changed, as short as it stays clear: the time today, then "Yesterday", the day of the week, the date; "" when the server
 * gives no time. Under a [headed] "Yesterday" it is the time of that day.
 */
fun shortly(updated: String, today: LocalDate, headed: Boolean = false): String {
    val at = runCatching { OffsetDateTime.parse(updated).atZoneSameInstant(ZoneId.systemDefault()) }.getOrNull() ?: return ""
    val day = at.toLocalDate()
    return when {
        !day.isBefore(today) -> at.format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT))
        day == today.minusDays(1) -> if (headed) at.format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)) else tr("Yesterday")
        day.isAfter(today.minusDays(7)) -> day.format(DateTimeFormatter.ofPattern("EEE"))
        day.year == today.year -> day.format(DateTimeFormatter.ofPattern("d MMM"))
        else -> day.format(DateTimeFormatter.ofPattern("MMM yyyy"))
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

    /** The same for what was done on the phone. */
    const val PHONED = "Phone: "

    /**
     * Transcript roles the app reads; the sandbox's checkpoints and the lines only messaging chats
     * have (thread, hostnote) stay on the server.
     */
    private val shownRoles = setOf("user", "assistant", "reasoning", "tool", "failure", "addon", "goal", "compacted", "cleared")

    fun path(id: String, rest: String = "") = Http.path(BASE, id) + rest

    suspend fun list(http: Http) = conversations(http, "$BASE?kind=chat&limit=200")

    /** The chats of one of the person's projects, newest first. */
    suspend fun inProject(http: Http, projectId: String) = conversations(http, Http.path("$BASE/projects", projectId) + "/chats?limit=200")

    /** The latest chats that automations started. */
    suspend fun ofAutomations(http: Http) = conversations(http, "$BASE?origin=trigger&limit=50")

    private suspend fun conversations(http: Http, path: String) = http.get(path).objects("conversations").map(::chat)

    /** Starts a chat with [model], or with a saved agent (which brings its own model); in a project when [projectId] is given; with [switches] set. */
    suspend fun create(http: Http, agentId: String? = null, model: String = http.config.model, projectId: String? = null, switches: Switches = Switches()) = chat(
        http.post(
            BASE,
            JSONObject().put("model", model).putOpt("agent_id", agentId).putOpt("project_id", projectId)
                .putOpt("switches", switches.takeUnless(Switches::untouched)?.json()),
        ),
    )

    /** One chat, as the list shows it. */
    suspend fun get(http: Http, id: String) = chat(http.get(path(id)))

    suspend fun delete(http: Http, id: String) = http.delete(path(id))

    /** The whole transcript. The server gives it in pages of [PAGE] lines, oldest first. */
    suspend fun lines(http: Http, id: String): List<Line> = withContext(Dispatchers.Default) {
        val all = mutableListOf<JSONObject>()
        do {
            val page = (http.get(path(id, "/messages?limit=$PAGE&after=${all.lastOrNull()?.optLong("seq") ?: 0}")).getJSONArray("messages")).objects()
            all += page
        } while (page.size == PAGE)
        all.filter { it.getString("role") in shownRoles }.map(::line)
    }

    private const val PAGE = 1000

    /** One transcript line as the server keeps it. */
    fun line(json: JSONObject) = Line(
        role = json.getString("role"),
        text = json.text("text"),
        seq = json.optLong("seq"),
        files = attached(json.optJSONArray("attachments")),
        ms = json.optLong("dur_ms"),
        turn = json.optInt("turn"),
        card = Card.of(json.optJSONObject("card")),
        made = Made.of(json.optJSONObject("card")),
        post = AddonPost.of(json.optJSONObject("addon")),
        mark = json.text("goal_event"),
    )

    /** Sends a message to the chat's model, or to [aim]; with [files] as a form, which the server saves in the chat's folder. */
    suspend fun send(http: Http, id: String, text: String, files: List<Upload> = emptyList(), aim: Aim = Aim()): Sent {
        val fields = mapOf("text" to text) + aim.fields
        return sent(if (files.isEmpty()) http.post(path(id, "/messages"), JSONObject(fields)) else http.form(path(id, "/messages"), "files", files, fields))
    }

    /** A server that doesn't say (an older one) has started the turn. */
    private fun sent(reply: JSONObject) = Sent(reply.optBoolean("started", !reply.has("pending_id")), reply.text("pending_id"), reply.optBoolean("waiting"))

    /** One of the person's files on the server, such as a photo sent in a chat. */
    suspend fun file(http: Http, path: String) = http.call("GET", "$BASE/files/content?path=" + Http.encode(path)) { it.all(25 shl 20) }

    suspend fun stop(http: Http, id: String) = http.post(path(id, "/stop"))

    suspend fun rename(http: Http, id: String, title: String) = http.patch(path(id), JSONObject().put("title", title))

    suspend fun switchModel(http: Http, id: String, model: String) = http.patch(path(id), JSONObject().put("model", model))

    suspend fun settings(http: Http, id: String) =
        http.get(path(id)).optJSONObject("settings")?.let { json ->
            ChatSettings(
                systemPrompt = json.text("system_prompt"),
                temperature = json.optDouble("temperature").takeUnless(Double::isNaN),
                topP = json.optDouble("top_p").takeUnless(Double::isNaN),
                topK = json.optInt("top_k", -1).takeIf { it >= 0 },
                reasoningEffort = json.text("reasoning_effort"),
                contextSize = json.optInt("context_size"),
            )
        } ?: ChatSettings()

    suspend fun saveSettings(http: Http, id: String, settings: ChatSettings) = http.patch(path(id), JSONObject().put(
            "settings",
            JSONObject()
                .put("system_prompt", settings.systemPrompt.takeIf(String::isNotBlank))
                .putOpt("temperature", settings.temperature)
                .putOpt("top_p", settings.topP)
                .putOpt("top_k", settings.topK)
                .put("reasoning_effort", settings.reasoningEffort.takeIf(String::isNotBlank))
                .put("context_size", settings.contextSize.takeIf { it > 0 }),
        ))

    /** Replaces the text of one of your messages, drops everything after it, and runs the chat again from it. */
    suspend fun edit(http: Http, id: String, seq: Long, text: String) =
        http.post(path(id, "/messages/$seq/edit"), JSONObject().put("text", text))

    /** Copies the chat up to and including line [seq] (all of it when null) into a new chat; the original stays as it is. */
    suspend fun fork(http: Http, id: String, seq: Long?): Chat =
        chat(http.post(path(id, "/fork"), JSONObject().putOpt("from_seq", seq)))

    /** Asks for the last reply again. */
    suspend fun regenerate(http: Http, id: String) = http.post(path(id, "/regenerate"))

    /** Goes on from where the last reply failed. */
    suspend fun goOn(http: Http, id: String) = http.post(path(id, "/resume"))

    /** The conversation as a document to keep or share. */
    fun parcel(chat: Chat) = Parcel(chat.title.ifBlank { tr("Chat") }.replace(Regex("""[\\/:*?"<>|\s]+"""), " ").trim().take(80) + ".md", path(chat.id, "/export"))

    /** Forgets the conversation so far; the chat itself stays. */
    suspend fun clear(http: Http, id: String) = http.post(path(id, "/clear"))

    /** Shortens what the model reads into a summary so longer chats fit it; gives the context's size in tokens before and after. */
    suspend fun compact(http: Http, id: String) = http.post(path(id, "/compact")).let { it.optInt("before") to it.optInt("after") }

    /**
     * Saves lines written on the phone (a conversation that ran here) for [chat]. The server has no "add
     * messages" call, only an import that makes a new chat. So a chat that loses nothing by it
     * ([copies]) is imported again with the lines at its end, in place of the old one; any other stays
     * as it is, and the lines become a chat of their own beside it. Returns the chat that has the lines.
     * If a step after the import fails, both chats stay: a spare copy, never a loss.
     */
    suspend fun saveLines(http: Http, chat: Chat, lines: List<Line>, at: String): Chat {
        val now = get(http, chat.id)
        val whole = copies(now, lines(http, chat.id))
        val export = http.get(path(chat.id, "/export?format=json"))
        val file = appended(if (whole) export else beside(export, lines, at), lines, at)
        val saved = chat(http.post("$BASE/import", JSONObject().put("chat", file).put("model", now.model.ifBlank { chat.model })))
        val _ = runCatching {
            if (now.projectId.isNotEmpty()) Projects.move(http, saved.id, now.projectId)
            if (whole) delete(http, chat.id)
        }
        return saved.copy(title = saved.title.ifBlank { file.text("title") }, model = saved.model.ifBlank { chat.model }, updated = at, projectId = now.projectId)
    }

    /** Whether an exported copy of [chat] with these [lines] is as good as the chat: only words and steps done on this phone, and no agent or other link. */
    fun copies(chat: Chat, lines: List<Line>) = chat.agentId.isEmpty() && chat.pulled.isEmpty() && !chat.automated && lines.all { line ->
        line.files.isEmpty() && line.card == null && (line.role in setOf("user", "assistant", "reasoning") || (line.role == "tool" && (line.text.startsWith(BROWSED) || line.text.startsWith(PHONED))))
    }

    /** An empty chat file named after the exported one, with its settings, for what was said with this phone's help. */
    private fun beside(export: JSONObject, lines: List<Line>, at: String) = JSONObject(export.toString())
        .put("title", export.text("title").ifBlank { "New chat" } + if (lines.any { it.text.startsWith(PHONED) }) " (phone)" else " (browser)")
        .put("created", at).put("updated", at).put("messages", JSONArray())

    /** The exported chat with [lines] added at its end, each stamped with [at]. */
    fun appended(export: JSONObject, lines: List<Line>, at: String): JSONObject = JSONObject(export.toString()).apply {
        val messages = optJSONArray("messages") ?: JSONArray().also { put("messages", it) }
        lines.forEach { messages.put(JSONObject().put("role", it.role).put("text", it.text).put("at", at)) }
    }

    fun attached(files: JSONArray?) = files.objects().map {
        Attached(it.text("name"), it.text("mime"), it.optLong("size"), it.text("path"), it.optBoolean("missing"))
    }

    /** A chat as the server's lists and records give it. */
    fun chat(json: JSONObject) = Chat(
        id = json.getString("id"),
        title = json.text("title"),
        model = json.text("model"),
        updated = json.text("updated").ifBlank { json.text("created") },
        agentId = json.text("agent_id"),
        running = json.optBoolean("running"),
        window = json.optJSONObject("harness")?.optInt("window") ?: 0,
        projectId = json.text("project_id"),
        pulled = json.texts("pulled_projects"),
        origin = json.text("origin"),
        originId = json.text("origin_id"),
    )
}
