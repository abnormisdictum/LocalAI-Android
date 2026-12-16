package app.localchat

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.dropWhile
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.takeWhile
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId

/**
 * A conversation kept on the server. [updated] is its last change as ISO-8601 text, when the server
 * says; [agentId] is set when it talks to a saved agent; [running] while a reply is being written.
 */
data class Chat(val id: String, val title: String, val model: String, val updated: String = "", val agentId: String = "", val running: Boolean = false)

/**
 * One transcript line: role is user, assistant, reasoning, tool or failure; [seq] is its place on the
 * server (0 until saved there); [files] are what a user message carried; [ms] how long the model
 * thought, on a reasoning line the server timed. A tool line is "name: what it was asked", then its result.
 */
data class Line(val role: String, val text: String, val seq: Long = 0, val files: List<Attached> = emptyList(), val ms: Long = 0)

/** A file a message carried: [path] in the person's files on the server ("" until it is saved there); [missing] once deleted there. */
data class Attached(val name: String, val mime: String, val size: Long = 0, val path: String = "", val missing: Boolean = false)

/** One live event of a running turn: for tool events, text is the tool line (see [Line]); [id] lets a stream resume after it. */
data class ChatEvent(val kind: String, val text: String, val id: String = "")

/** A chat's own model settings; null or empty means the model's default. */
data class ChatSettings(
    val systemPrompt: String = "",
    val temperature: Double? = null,
    val topP: Double? = null,
    val topK: Int? = null,
    val reasoningEffort: String = "",
    val contextSize: Int = 0,
)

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

/** Puts a finished tool call's result into the line its start made. */
fun List<Line>.finish(tool: String): List<Line> =
    indexOfLast { it.role == "tool" && it.text == tool.substringBefore('\n') }.let { at -> if (at < 0) this else take(at) + this[at].copy(text = tool) + drop(at + 1) }

/** Adds streamed text to the last line when it has the same role, or starts a new line. */
fun List<Line>.extend(role: String, text: String): List<Line> =
    if (lastOrNull()?.role == role) dropLast(1) + last().let { it.copy(text = it.text + text) } else this + Line(role, text)

/** The server's chats (/api/chats): the list, one chat's transcript, live events, and every change to a chat. */
object Chats {
    private const val BASE = "/api/chats"

    /** Transcript roles the app shows; bookkeeping lines (checkpoints, goals...) stay on the server. */
    private val shownRoles = setOf("user", "assistant", "reasoning", "tool", "failure")

    private fun path(id: String, rest: String = "") = Api.path(BASE, id) + rest

    suspend fun list(config: ServerConfig) = Json.objects(JSONObject(Api.get(config, "$BASE?kind=chat")).getJSONArray("conversations")).map(::chat)

    /** Starts a chat with [model], or with a saved agent (which brings its own model); in a project when [projectId] is given. */
    suspend fun create(config: ServerConfig, agentId: String? = null, model: String = config.model, projectId: String? = null) =
        chat(JSONObject(Api.post(config, BASE, JSONObject().put("model", model).putOpt("agent_id", agentId).putOpt("project_id", projectId).toString())))

    /** One chat, as the list shows it. */
    suspend fun get(config: ServerConfig, id: String) = chat(JSONObject(Api.get(config, path(id))))

    suspend fun delete(config: ServerConfig, id: String) = Api.delete(config, path(id))

    suspend fun lines(config: ServerConfig, id: String) =
        Json.objects(JSONObject(Api.get(config, path(id, "/messages?limit=1000"))).getJSONArray("messages"))
            .filter { it.getString("role") in shownRoles }
            .map { Line(it.getString("role"), it.optString("text"), it.optLong("seq"), attached(it.optJSONArray("attachments")), it.optLong("dur_ms")) }

    /** Sends a message; with [files] as a form, which the server saves in the chat's folder. */
    suspend fun send(config: ServerConfig, id: String, text: String, files: List<Upload> = emptyList()) =
        if (files.isEmpty()) Api.post(config, path(id, "/messages"), JSONObject().put("text", text).toString())
        else Api.form(config, path(id, "/messages"), "files", files, mapOf("text" to text))

    /** One of the person's files on the server, such as a photo sent in a chat. */
    suspend fun file(config: ServerConfig, path: String) = Api.bytes(config, "$BASE/files/content?path=" + Api.encode(path), limit = 25 shl 20)

    suspend fun stop(config: ServerConfig, id: String) = Api.post(config, path(id, "/stop"))

    /**
     * Live events of a chat. With [after] (the id of the last event received) the server first replays
     * what was missed, or sends "resync" when it can't. [onOpen] runs once the stream is connected,
     * so nothing sent from it is missed.
     */
    fun events(config: ServerConfig, id: String, after: String = "", onOpen: suspend () -> Unit): Flow<ChatEvent> =
        Api.events(config, path(id, "/events") + after.takeIf(String::isNotEmpty)?.let { "?after=" + Api.encode(it) }.orEmpty(), onOpen).map { event ->
            JSONObject(event.data).let { ChatEvent(it.getString("kind"), it.optJSONObject("tool")?.let(::toolLine) ?: it.optString("text"), event.id) }
        }

    /** A tool event as the transcript keeps the call: its start gives the first line, its end adds the result. */
    private fun toolLine(tool: JSONObject) =
        tool.optString("name") + ": " + tool.optString("summary") + tool.optString("output").takeIf(String::isNotEmpty)?.let { "\n" + it }.orEmpty()

    /** Sends [text] and gives the words of the reply to it as they are written, ending with its turn. */
    fun answer(config: ServerConfig, id: String, text: String): Flow<String> =
        events(config, id) { send(config, id, text) }
            .dropWhile { it.kind != "turn_start" } // a chat that is busy runs the message once its current turn ends
            .takeWhile { it.kind != "turn_end" }
            .onEach { if (it.kind == "error") error(it.text) }
            .filter { it.kind == "text" }
            .map { it.text }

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

    /** Shortens the conversation into a summary so longer chats fit the model. */
    suspend fun compact(config: ServerConfig, id: String) = Api.post(config, path(id, "/compact"))

    /**
     * Adds lines written on the phone (a browser conversation) to a server chat. The server has no
     * "add messages" call, so the chat is exported, extended, imported as a new chat, and the old one
     * deleted only once the new one exists. Returns the new chat.
     */
    suspend fun saveLines(config: ServerConfig, chat: Chat, lines: List<Line>, at: String): Chat {
        val export = JSONObject(Api.get(config, path(chat.id, "/export?format=json")))
        val saved = JSONObject(Api.post(config, "$BASE/import", JSONObject().put("chat", appended(export, lines, at)).put("model", chat.model).toString()))
        Api.delete(config, path(chat.id))
        return chat(saved).let { it.copy(title = it.title.ifBlank { chat.title }, model = it.model.ifBlank { chat.model }, updated = at) }
    }

    /** The exported chat with [lines] added at its end, each stamped with [at]. */
    fun appended(export: JSONObject, lines: List<Line>, at: String): JSONObject = JSONObject(export.toString()).apply {
        val messages = optJSONArray("messages") ?: JSONArray().also { put("messages", it) }
        lines.forEach { messages.put(JSONObject().put("role", it.role).put("text", it.text).put("at", at)) }
    }

    private fun attached(files: JSONArray?) = Json.objects(files).map {
        Attached(it.optString("name"), it.optString("mime"), it.optLong("size"), it.optString("path"), it.optBoolean("missing"))
    }

    private fun chat(json: JSONObject) = Chat(
        id = json.getString("id"),
        title = json.optString("title"),
        model = json.optString("model"),
        updated = json.optString("updated").ifBlank { json.optString("created") },
        agentId = json.optString("agent_id"),
        running = json.optBoolean("running"),
    )
}
