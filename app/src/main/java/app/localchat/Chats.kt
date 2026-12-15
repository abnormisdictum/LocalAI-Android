package app.localchat

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONObject

/** A conversation kept on the server. */
data class Chat(val id: String, val title: String, val model: String)

/** One transcript line: role is user, assistant, reasoning, tool or failure. */
data class Line(val role: String, val text: String)

/** One live event of a running turn: for tool events, text is the tool's name. */
data class ChatEvent(val kind: String, val text: String)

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
            .map { Line(it.getString("role"), it.optString("text")) }

    suspend fun send(config: ServerConfig, id: String, text: String) =
        Api.post(config, "/api/chats/$id/messages", JSONObject().put("text", text).toString())

    suspend fun stop(config: ServerConfig, id: String) = Api.post(config, "/api/chats/$id/stop")

    /** Live events of a chat. [onOpen] runs once the stream is connected, so nothing sent from it is missed. */
    fun events(config: ServerConfig, id: String, onOpen: suspend () -> Unit): Flow<ChatEvent> =
        Api.events(config, "/api/chats/$id/events", onOpen).map(::event)

    private fun event(data: String) = JSONObject(data).let { json ->
        ChatEvent(json.getString("kind"), json.optJSONObject("tool")?.optString("name") ?: json.optString("text"))
    }

    private fun chat(json: JSONObject) = Chat(json.getString("id"), json.optString("title"), json.optString("model"))
}
