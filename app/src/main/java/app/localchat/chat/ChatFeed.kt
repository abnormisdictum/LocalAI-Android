package app.localchat.chat

import app.localchat.core.Http
import app.localchat.core.Pause
import app.localchat.core.Signal
import app.localchat.core.live
import app.localchat.core.text
import app.localchat.core.texts
import app.localchat.projects.Waiting
import java.io.EOFException
import java.io.IOException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import org.json.JSONObject

/** One live event of a chat, as the app uses it. */
sealed interface ChatEvent {
    /**
     * The stream is connected. [caughtUp] is false when events may have been missed (the first
     * connection, or the server could not replay what was missed): read the transcript.
     */
    data class Connected(val caughtUp: Boolean) : ChatEvent

    /** The stream dropped [times] times in a row and is being connected again; [cause] says why. */
    data class Dropped(val times: Int, val cause: Throwable) : ChatEvent

    /** The model began turn [turn] (0 when the server doesn't number it). */
    data class TurnStart(val turn: Int = 0) : ChatEvent

    /** Words of the answer, written in [turn]. */
    data class Text(val text: String, val turn: Int = 0) : ChatEvent

    data class Reasoning(val text: String, val turn: Int = 0) : ChatEvent

    /** A tool call began, or ended ([done]): [line] is its transcript line, carrying the call's id. */
    data class Tool(val line: Line, val done: Boolean) : ChatEvent

    /** Messages that waited (by their pending ids) reached the model in the running turn. */
    data class Delivered(val ids: List<String>) : ChatEvent

    data class Failed(val text: String) : ChatEvent

    data object TurnEnd : ChatEvent

    /** A model request ended, and this is what it used. */
    data class Request(val usage: Usage) : ChatEvent

    /** The model's context was compacted, from [before] to [after] tokens. */
    data class Compacted(val before: Int, val after: Int) : ChatEvent

    /** What the chat does by itself changed (its loops): read how it stands. */
    data object Standing : ChatEvent

    /** The transcript changed in a way events don't carry (an add-on posted): read it again. */
    data object Changed : ChatEvent

    /** The model's context was cleared: it starts afresh from the next turn. */
    data object Cleared : ChatEvent

    /** What waits for the person may have changed (a proposal, a command or a sub-agent asks, or was answered): read it again. */
    data object Waiting : ChatEvent
}

/**
 * A chat's live events (/api/chats/{id}/events), for as long as they are collected. LocalAI keeps
 * the stream open between turns, so the phone sleeping or a network switch drops it now and then:
 * it is connected again at once, then less often (up to every 30 seconds), resuming after the last
 * event received. Only a refusal (the chat is gone, the key no longer works) ends it, as a [ServerError].
 */
object ChatFeed {
    /** A person waits for these events, so a lost connection is made again sooner than others. */
    private val PAUSE = Pause(first = 1_000, longest = 30_000)

    fun of(http: Http, id: String): Flow<ChatEvent> = flow {
        var resumes = false
        var drops = 0
        http.live(pause = PAUSE) { after -> Http.query(Chats.path(id, "/events"), "after" to after.ifEmpty { null }) }.collect { signal ->
            when (signal) {
                Signal.Open -> {
                    drops = 0
                    emit(ChatEvent.Connected(caughtUp = resumes)) // with an id, the server replays what was missed (or says resync)
                }
                is Signal.Event -> {
                    if (signal.id.isNotEmpty()) resumes = true
                    parse(signal.data)?.let { emit(it) }
                }
                is Signal.Down -> emit(ChatEvent.Dropped(++drops, signal.why))
            }
        }
    }

    /** One event's JSON as the app uses it; null for kinds the app doesn't show. */
    fun parse(data: String): ChatEvent? = runCatching { JSONObject(data) }.getOrNull()?.let { json ->
        val turn = json.optInt("turn")
        when (val kind = json.text("kind")) {
            "turn_start" -> ChatEvent.TurnStart(turn)
            "text" -> ChatEvent.Text(json.text("text"), turn)
            "reasoning" -> ChatEvent.Reasoning(json.text("text"), turn)
            "tool_start", "tool_end" -> json.optJSONObject("tool")?.let { ChatEvent.Tool(toolLine(it, turn), done = kind == "tool_end") }
            "pending_delivered" -> ChatEvent.Delivered(json.texts("ids"))
            "error" -> ChatEvent.Failed(json.text("text").ifEmpty { json.text("detail") }.ifEmpty { "The reply failed." })
            "turn_end" -> ChatEvent.TurnEnd
            "usage" -> json.optJSONObject("usage")?.let { ChatEvent.Request(usage(it)) }
            "compacted" -> ChatEvent.Compacted(json.optInt("before"), json.optInt("after"))
            "posted", "goal" -> ChatEvent.Changed
            "loops" -> ChatEvent.Standing
            "cleared" -> ChatEvent.Cleared
            "trigger_proposed", "host_exec_consent", "egress_consent", "egress_card", "handover", "sub_agent_started", "sub_agent_done" -> ChatEvent.Waiting
            "resync" -> ChatEvent.Connected(caughtUp = false)
            else -> null
        }
    }

    private fun usage(json: JSONObject) = Usage(
        used = json.optInt("used"),
        limit = json.optInt("limit"),
        completion = json.optInt("completion"),
        speed = json.optDouble("tokens_per_second", 0.0),
        model = json.text("model"),
        promptMs = json.optDouble("prompt_ms", 0.0),
    )

    /** A tool event as the transcript keeps the call: "name: what it was asked", then the result (and what it points at) once it ended. */
    private fun toolLine(tool: JSONObject, turn: Int) = Line(
        role = "tool",
        text = tool.text("name") + ": " + tool.text("summary") + tool.text("output").takeIf(String::isNotEmpty)?.let { "\n" + it }.orEmpty(),
        seq = tool.optLong("seq"),
        call = tool.text("call_id"),
        turn = turn,
        card = Card.of(tool.optJSONObject("card")),
        made = Made.of(tool.optJSONObject("card")),
    )
}
