package app.localchat

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import org.json.JSONObject
import java.io.EOFException
import java.io.IOException

/** One live event of a chat, as the app uses it. */
sealed interface ChatEvent {
    /**
     * The stream is connected. [caughtUp] is false when events may have been missed (the first
     * connection, or the server could not replay what was missed): read the transcript.
     */
    data class Connected(val caughtUp: Boolean) : ChatEvent

    /** The stream dropped [times] times in a row and is being connected again; [cause] says why. */
    data class Dropped(val times: Int, val cause: Throwable) : ChatEvent

    data object TurnStart : ChatEvent

    data class Text(val text: String) : ChatEvent

    data class Reasoning(val text: String) : ChatEvent

    /** A tool call began, or ended ([done]): [line] is its transcript line, carrying the call's id. */
    data class Tool(val line: Line, val done: Boolean) : ChatEvent

    /** Messages that waited (by their pending ids) reached the model in the running turn. */
    data class Delivered(val ids: List<String>) : ChatEvent

    data class Failed(val text: String) : ChatEvent

    data object TurnEnd : ChatEvent

    /** A model request sent [used] tokens of context, out of a window of [limit] (0 when the server doesn't know it). */
    data class Usage(val used: Int, val limit: Int) : ChatEvent

    /** The model's context was compacted, from [before] to [after] tokens. */
    data class Compacted(val before: Int, val after: Int) : ChatEvent

    /** The transcript changed in a way events don't carry (an add-on posted): read it again. */
    data object Changed : ChatEvent

    /** The model's context was cleared: it starts afresh from the next turn. */
    data object Cleared : ChatEvent
}

/**
 * A chat's live events (/api/chats/{id}/events), for as long as they are collected. LocalAI keeps
 * the stream open between turns, so the phone sleeping or a network switch drops it now and then:
 * it is connected again at once, then less often (up to every [MAX_WAIT_MS]), resuming after the last
 * event received. Only a refusal (the chat is gone, the key no longer works) ends it, as a [ServerError].
 */
object ChatFeed {
    private const val MAX_WAIT_MS = 30_000L

    fun of(config: ServerConfig, id: String): Flow<ChatEvent> = flow {
        var last = ""
        var drops = 0
        while (true) {
            val failure = try {
                Api.events(config, Chats.path(id, "/events") + last.takeIf(String::isNotEmpty)?.let { "?after=" + Api.encode(it) }.orEmpty()).collect { sse ->
                    when (sse) {
                        Sse.Open -> {
                            drops = 0
                            emit(ChatEvent.Connected(caughtUp = last.isNotEmpty())) // with an id, the server replays what was missed (or says resync)
                        }
                        is Sse.Event -> {
                            if (sse.id.isNotEmpty()) last = sse.id
                            parse(sse.data)?.let { emit(it) }
                        }
                    }
                }
                EOFException("The server ended the stream")
            } catch (failure: IOException) {
                if (failure is ServerError && failure.code < 500 && failure.code != 429) throw failure
                failure
            }
            emit(ChatEvent.Dropped(++drops, failure))
            delay(minOf(MAX_WAIT_MS, 1_000L shl minOf(drops - 1, 5)))
        }
    }

    /** One event's JSON as the app uses it; null for kinds the app doesn't show. */
    fun parse(data: String): ChatEvent? = runCatching { JSONObject(data) }.getOrNull()?.let { json ->
        when (val kind = json.optString("kind")) {
            "turn_start" -> ChatEvent.TurnStart
            "text" -> ChatEvent.Text(json.optString("text"))
            "reasoning" -> ChatEvent.Reasoning(json.optString("text"))
            "tool_start", "tool_end" -> json.optJSONObject("tool")?.let { ChatEvent.Tool(toolLine(it), done = kind == "tool_end") }
            "pending_delivered" -> ChatEvent.Delivered(Json.strings(json.optJSONArray("ids")))
            "error" -> ChatEvent.Failed(json.optString("text").ifEmpty { json.optString("detail") }.ifEmpty { "The reply failed." })
            "turn_end" -> ChatEvent.TurnEnd
            "usage" -> json.optJSONObject("usage")?.let { ChatEvent.Usage(it.optInt("used"), it.optInt("limit")) }
            "compacted" -> ChatEvent.Compacted(json.optInt("before"), json.optInt("after"))
            "posted" -> ChatEvent.Changed
            "cleared" -> ChatEvent.Cleared
            "resync" -> ChatEvent.Connected(caughtUp = false)
            else -> null
        }
    }

    /** A tool event as the transcript keeps the call: "name: what it was asked", then the result once it ended. */
    private fun toolLine(tool: JSONObject) = Line(
        role = "tool",
        text = tool.optString("name") + ": " + tool.optString("summary") + tool.optString("output").takeIf(String::isNotEmpty)?.let { "\n" + it }.orEmpty(),
        seq = tool.optLong("seq"),
        call = tool.optString("call_id"),
    )
}
