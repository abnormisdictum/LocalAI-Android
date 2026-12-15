package app.localchat.browser

import androidx.compose.runtime.setValue

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import app.localchat.BrowserError
import app.localchat.Chat
import app.localchat.Completions
import app.localchat.Feedback
import app.localchat.Json
import app.localchat.Line
import app.localchat.Models
import app.localchat.Session
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.json.JSONArray

/** What the model has seen in one chat's browser so far, and the lines not yet saved to the server. */
private class Browsing(val messages: JSONArray, val vision: Boolean, var unsaved: List<Line> = emptyList())

/**
 * The chats that may use the browser on this phone, as the person allowed each one. A browser turn
 * runs here, not on the server: the server's model decides, the phone's browser acts. Lines go to
 * [onLine] as they come; [onTurnEnd] says when a turn is over.
 */
class BrowserChats(
    private val session: Session,
    private val feedback: Feedback,
    private val scope: CoroutineScope,
    private val link: BrowserLink,
    private val onLine: (chat: String, Line) -> Unit,
    private val onTurnEnd: (chat: String) -> Unit,
) {
    /** Chats with the browser open. */
    var open by mutableStateOf(emptySet<String>()); private set

    /** What each chat's browser is doing right now; absent while it is idle. */
    var steps by mutableStateOf(emptyMap<String, String>()); private set

    private val sessions = mutableMapOf<String, Browsing>()
    private val turns = mutableMapOf<String, Job>()

    fun isOpen(chat: String) = chat in open

    fun working(chat: String) = chat in steps

    fun unsaved(chat: String) = sessions[chat]?.unsaved.orEmpty()

    /**
     * Opens [chat]'s browser with the conversation so far. Returns the ad blockers that failed to load
     * (the browser works without them); throws [BrowserError] when the browser itself can't start.
     */
    suspend fun start(chat: Chat, lines: List<Line>): List<String> {
        val model = chat.model.ifBlank { session.config.model }
        val vision = runCatching { Models.detailed(session.config).find { it.id == model }?.capabilities.orEmpty().any { "vision" in it.lowercase() || "multimodal" in it.lowercase() } }
            .getOrDefault(false)
        sessions[chat.id] = Browsing(BrowserAgent.start(lines), vision)
        open = open + chat.id
        val opened = link.open(chat.id)
        opened.optString("error").takeIf(String::isNotEmpty)?.let { close(chat.id); throw BrowserError(it) }
        return Json.strings(opened.optJSONArray("problems"))
    }

    /** One browser turn: asks the model, carries out its browser steps, and repeats until it answers. */
    fun send(chat: Chat, text: String) {
        val state = sessions.getValue(chat.id)
        val mark = state.messages.length()
        state.messages.put(Completions.message("user", text))
        add(chat.id, Line("user", text))
        turns[chat.id] = scope.launch {
            runCatching {
                BrowserAgent.turn(
                    session.config, chat.model.ifBlank { session.config.model }, state.messages, state.vision,
                    act = { tool, args -> link.act(chat.id, tool, args) },
                    onStep = { steps = steps + (chat.id to it) },
                    onLine = { add(chat.id, it) },
                )
            }.onSuccess { add(chat.id, Line("assistant", it)) }.onFailure {
                // A half-finished exchange would confuse the model next time: keep only the question.
                while (state.messages.length() > mark + 1) state.messages.remove(state.messages.length() - 1)
                if (it !is CancellationException) feedback.fail(it)
            }
            steps = steps - chat.id
            onTurnEnd(chat.id)
        }
    }

    /** Stops [chat]'s running browser turn; false when none was running. */
    fun stop(chat: String): Boolean = turns[chat]?.takeIf { it.isActive }?.cancel() != null

    /** Closes [chat]'s browser and returns what was said meanwhile, for saving to the server. */
    fun close(chat: String): List<Line> {
        turns.remove(chat)?.cancel()
        val state = sessions.remove(chat) ?: return emptyList()
        open = open - chat
        link.close(chat, last = open.isEmpty())
        return state.unsaved
    }

    /** Closes every browser, so the browser's process ends. */
    fun closeAll() = open.forEach(::close)

    private fun add(chat: String, line: Line) {
        sessions[chat]?.let { it.unsaved += line }
        onLine(chat, line)
    }
}
