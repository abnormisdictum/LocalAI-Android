package app.localchat

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId

/** A conversation kept on the server; [updated] is its last change as ISO-8601 text, when the server says. */
/** [agentId] is set when the chat talks to a saved agent; [running] while a reply is being written on the server. */
data class Chat(val id: String, val title: String, val model: String, val updated: String = "", val agentId: String = "", val running: Boolean = false)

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

/** One transcript line: role is user, assistant, reasoning, tool or failure; [seq] is its place on the server (0 while still streaming or not saved). */
data class Line(val role: String, val text: String, val seq: Long = 0)

/** One live event of a running turn: for tool events, text is the tool's name; [id] lets a stream resume after it. */
data class ChatEvent(val kind: String, val text: String, val id: String = "")

/** Adds streamed text to the last line when it has the same role, or starts a new line. */
fun List<Line>.extend(role: String, text: String): List<Line> =
    if (lastOrNull()?.role == role) dropLast(1) + last().let { it.copy(text = it.text + text) } else this + Line(role, text)

/** The server's chats (/api/chats): conversations, their transcripts and live events. */
object Chats {
    /** Transcript roles the app shows; bookkeeping lines (checkpoints, goals...) stay on the server. */
    private val shownRoles = setOf("user", "assistant", "reasoning", "tool", "failure")

    suspend fun list(config: ServerConfig) =
        Json.objects(JSONObject(Api.get(config, "/api/chats?kind=chat")).getJSONArray("conversations")).map(::chat)

    /** Starts a chat with the chosen model, or with a saved agent (which brings its own model). */
    suspend fun create(config: ServerConfig, agentId: String? = null) = chat(
        JSONObject(Api.post(config, "/api/chats", JSONObject().put("model", config.model).putOpt("agent_id", agentId).toString())),
    )

    suspend fun delete(config: ServerConfig, id: String) = Api.delete(config, "/api/chats/$id")

    suspend fun lines(config: ServerConfig, id: String) =
        Json.objects(JSONObject(Api.get(config, "/api/chats/$id/messages?limit=1000")).getJSONArray("messages"))
            .filter { it.getString("role") in shownRoles }
            .map { Line(it.getString("role"), it.optString("text"), it.optLong("seq")) }

    suspend fun send(config: ServerConfig, id: String, text: String) =
        Api.post(config, "/api/chats/$id/messages", JSONObject().put("text", text).toString())

    suspend fun stop(config: ServerConfig, id: String) = Api.post(config, "/api/chats/$id/stop")

    /**
     * Live events of a chat. With [after] (the id of the last event received) the server first replays
     * what was missed, or sends "resync" when it can't. [onOpen] runs once the stream is connected,
     * so nothing sent from it is missed.
     */
    fun events(config: ServerConfig, id: String, after: String = "", onOpen: suspend () -> Unit): Flow<ChatEvent> =
        Api.events(config, "/api/chats/$id/events" + after.takeIf(String::isNotEmpty)?.let { "?after=" + Api.segment(it) }.orEmpty(), onOpen).map(::event)

    private fun event(event: ServerEvent) = JSONObject(event.data).let { json ->
        ChatEvent(json.getString("kind"), json.optJSONObject("tool")?.optString("name") ?: json.optString("text"), event.id)
    }

    private fun chat(json: JSONObject) =
        Chat(json.getString("id"), json.optString("title"), json.optString("model"), json.optString("updated").ifBlank { json.optString("created") }, json.optString("agent_id"), json.optBoolean("running"))
}

/** A chat's own model settings; null or empty means the model's default. */
data class ChatSettings(
    val systemPrompt: String = "",
    val temperature: Double? = null,
    val topP: Double? = null,
    val topK: Int? = null,
    val reasoningEffort: String = "",
    val contextSize: Int = 0,
)

/** Changes to one chat: its name, model and settings, and turn commands (regenerate, clear, compact). */
object ChatEdits {
    private fun path(id: String, rest: String = "") = "/api/chats/${Api.segment(id)}$rest"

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

    suspend fun rename(config: ServerConfig, id: String, title: String) = Api.patch(config, path(id), JSONObject().put("title", title).toString())

    suspend fun switchModel(config: ServerConfig, id: String, model: String) = Api.patch(config, path(id), JSONObject().put("model", model).toString())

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
    suspend fun fork(config: ServerConfig, id: String, seq: Long?): Chat = JSONObject(Api.post(config, path(id, "/fork"), JSONObject().putOpt("from_seq", seq).toString())).let {
        Chat(it.getString("id"), it.optString("title"), it.optString("model"), it.optString("updated"))
    }

    /** Asks for the last reply again. */
    suspend fun regenerate(config: ServerConfig, id: String) = Api.post(config, path(id, "/regenerate"))

    /** Forgets the conversation so far; the chat itself stays. */
    suspend fun clear(config: ServerConfig, id: String) = Api.post(config, path(id, "/clear"))

    /**
     * Adds lines written on the phone (a browser conversation) to a server chat. The server has no
     * "add messages" call, so the chat is exported, extended, imported as a new chat, and the old one
     * deleted only once the new one exists. Returns the new chat.
     */
    suspend fun saveLines(config: ServerConfig, chat: Chat, lines: List<Line>, at: String): Chat {
        val export = JSONObject(Api.get(config, path(chat.id, "/export?format=json")))
        val saved = JSONObject(Api.post(config, "/api/chats/import", JSONObject().put("chat", appended(export, lines, at)).put("model", chat.model).toString()))
        Api.delete(config, path(chat.id))
        return Chat(saved.getString("id"), saved.optString("title").ifBlank { chat.title }, saved.optString("model").ifBlank { chat.model }, at)
    }

    /** The exported chat with [lines] added at its end, each stamped with [at]. */
    fun appended(export: JSONObject, lines: List<Line>, at: String): JSONObject = JSONObject(export.toString()).apply {
        val messages = optJSONArray("messages") ?: JSONArray().also { put("messages", it) }
        lines.forEach { messages.put(JSONObject().put("role", it.role).put("text", it.text).put("at", at)) }
    }

    /** Shortens the conversation into a summary so longer chats fit the model. */
    suspend fun compact(config: ServerConfig, id: String) = Api.post(config, path(id, "/compact"))
}
