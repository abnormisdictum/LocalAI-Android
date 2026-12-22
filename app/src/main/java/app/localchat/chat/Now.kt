package app.localchat.chat

import app.localchat.core.Http
import app.localchat.core.objects
import app.localchat.core.optional
import app.localchat.core.text
import app.localchat.core.tr
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import org.json.JSONObject

/** A message that waits for the model: it reaches it at the running reply's next step, or once sent now. [id] is "" until the server has it. */
data class Pending(val id: String, val text: String, val files: List<Attached> = emptyList())

/** The chat's place in line for its [agent], which already runs as often as it may; [gaveUp] once it waited too long. */
data class AgentQueue(val agent: String, val place: Int, val gaveUp: Boolean)

/** What a chat works towards by itself. [state] is active, paused, blocked or done; [turn] of [maxTurns] automatic turns were used. */
data class Goal(val text: String, val state: String, val pausedBy: String = "", val note: String = "", val turn: Int = 0, val maxTurns: Int = 0) {
    val active get() = state == "active"
    val waits get() = state == "paused" || state == "blocked"

    /** How it stands, in a line. */
    val status
        get() = when (state) {
            "active" -> if (turn > 0 && maxTurns > 0) tr("Goal · turn {} of {}", minOf(turn, maxTurns), maxTurns) else tr("Goal · starting")
            "paused" -> tr("Goal paused.") + " " + when (pausedBy) {
                "turn_limit" -> tr("It used all its automatic turns. Resume to give it more.")
                "step_limit" -> tr("It used all its steps. Resume to give it more.")
                "error" -> tr("A turn failed. Resume to try again.")
                "interrupted" -> tr("The server stopped during a turn. Resume to go on.")
                "agent_paused" -> tr("Its agent is paused.")
                else -> tr("You paused it.")
            }
            "blocked" -> tr("Needs you") + note.prefixed(": ")
            else -> tr("Goal reached") + note.prefixed(": ")
        }

    private fun String.prefixed(before: String) = if (isBlank()) "" else before + this
}

/**
 * A prompt the chat sends itself again: every [seconds] seconds, or (0) when the model asks for it. A
 * [watch] is one the server checks by itself, waking the model once. [state] is pending (waits for
 * the person's yes), active, paused or ended; [next] is when it runs again, as ISO-8601 text.
 */
data class Loop(
    val id: String,
    val prompt: String,
    val seconds: Long = 0,
    val state: String = "active",
    val running: Boolean = false,
    val next: String = "",
    val watch: Boolean = false,
    val reason: String = "",
) {
    /** How it stands, such as "Every 2 h · next at 14:00". */
    val status
        get() = listOfNotNull(
            if (watch) tr("Checked by the server") else if (seconds > 0) tr("Every {}", every(seconds)) else tr("When the model asks"),
            when {
                state == "pending" -> tr("waits for your OK")
                state == "paused" -> "paused" + if (reason.isBlank()) "" else " ($reason)"
                running -> tr("running now")
                else -> clock(next)?.let { tr("next at {}", it) }
            },
        ).joinToString(" · ")

    private companion object {
        fun every(seconds: Long) = when {
            seconds % 3600 == 0L -> "${seconds / 3600} h"
            seconds % 60 == 0L -> tr("{} min", seconds / 60)
            else -> "$seconds s"
        }

        fun clock(time: String) = runCatching {
            OffsetDateTime.parse(time).atZoneSameInstant(ZoneId.systemDefault()).format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT))
        }.getOrNull()
    }
}

/** A sub-agent at work for the chat. */
data class Helper(val id: String, val title: String)

/**
 * How a chat stands right now, apart from its transcript: its record, the messages that wait for the
 * model, its place in line for its agent, its goal and its loops that haven't ended.
 */
data class Now(val chat: Chat, val pending: List<Pending> = emptyList(), val queue: AgentQueue? = null, val goal: Goal? = null, val loops: List<Loop> = emptyList()) {
    companion object {
        /** [json] is the server's record of one chat (GET /api/chats/{id}). */
        fun of(json: JSONObject) = Now(
            chat = Chats.chat(json),
            pending = json.objects("pending").map { Pending(it.getString("id"), it.text("text"), Chats.attached(it.optJSONArray("attachments"))) },
            queue = json.optJSONObject("waiting")?.let { AgentQueue(it.text("agent_name").ifBlank { tr("the agent") }, it.optInt("place"), it.optBoolean("timed_out")) },
            goal = goal(json.optJSONObject("goal")),
            loops = json.objects("loops").map(::loop).filter { it.state != "ended" },
        )

        private fun goal(json: JSONObject?) = json?.let {
            Goal(it.text("text"), it.text("state"), it.text("paused_by"), it.text("note"), it.optInt("turns"), it.optInt("max_turns"))
        }

        private fun loop(json: JSONObject) = json.optJSONObject("watch").let { watch ->
            Loop(
                id = json.getString("id"),
                prompt = watch?.text("reason")?.ifBlank { null } ?: json.text("prompt"),
                seconds = json.optLong("interval_seconds"),
                state = json.text("state"),
                running = json.optBoolean("running"),
                next = (watch?.text("next_check") ?: json.text("next")),
                watch = watch != null,
                reason = json.text("reason"),
            )
        }
    }
}

/** The server's two records of a chat at one moment: the chat itself and its sub-agents. */
class Glance(val chat: JSONObject, val agents: JSONObject) {
    val now get() = Now.of(chat)

    /** The sub-agents at work. */
    val helpers get() = agents.objects("sub_agents").filter { it.optBoolean("running") }.map { Helper(it.getString("id"), it.text("title").ifBlank { tr("Helper") }) }
}

/** What a chat does by itself, and the messages that wait in it: every call that reads or changes them. */
object Standing {
    /** How [chat] stands and who works for it, read at the same time; a server that has no sub-agents to list has none. */
    suspend fun look(http: Http, chat: String): Glance = coroutineScope {
        val agents = async { optional(JSONObject()) { http.get(Chats.path(chat, "/agents")) } }
        Glance(http.get(Chats.path(chat)), agents.await())
    }

    suspend fun stopHelper(http: Http, chat: String, id: String) = http.post(Chats.path(chat, "/agents/" + Http.encode(id) + "/stop"))

    suspend fun setGoal(http: Http, chat: String, text: String) = http.put(Chats.path(chat, "/goal"), JSONObject().put("text", text))

    suspend fun resumeGoal(http: Http, chat: String) = http.post(Chats.path(chat, "/goal/resume"))

    suspend fun clearGoal(http: Http, chat: String) = http.delete(Chats.path(chat, "/goal"))

    /** Repeats [prompt] in [chat] every [interval] (such as 30s, 5m or 2h; "" when the model asks for it). */
    suspend fun startLoop(http: Http, chat: String, interval: String, prompt: String) =
        http.post(Chats.path(chat, "/loops"), JSONObject().put("interval", interval).put("prompt", prompt))

    /** Pauses a loop, or lets it run (which also says yes to one that waits for it). */
    suspend fun runLoop(http: Http, chat: String, id: String, on: Boolean) =
        http.put(Chats.path(chat, "/loops/" + Http.encode(id)), JSONObject().put("state", if (on) "active" else "paused"))

    suspend fun endLoop(http: Http, chat: String, id: String) = http.delete(Chats.path(chat, "/loops/" + Http.encode(id)))

    suspend fun editPending(http: Http, chat: String, id: String, text: String) =
        http.patch(Chats.path(chat, "/pending/" + Http.encode(id)), JSONObject().put("text", text))

    suspend fun cancelPending(http: Http, chat: String, id: String) = http.delete(Chats.path(chat, "/pending/" + Http.encode(id)))

    /** Starts a turn from the messages that wait, after a reply that was stopped or failed. */
    suspend fun sendNow(http: Http, chat: String) = http.post(Chats.path(chat, "/send-now"))

    /** Takes the chat out of the line for its agent; its messages stay. */
    suspend fun leaveQueue(http: Http, chat: String) = http.post(Chats.path(chat, "/stop-waiting"))
}
