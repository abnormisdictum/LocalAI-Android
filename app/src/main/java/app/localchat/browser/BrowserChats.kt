package app.localchat.browser

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.localchat.Feedback
import app.localchat.Session
import app.localchat.agents.Agents
import app.localchat.chat.Chat
import app.localchat.chat.Chats
import app.localchat.chat.Completions
import app.localchat.chat.Line
import app.localchat.core.BrowserError
import app.localchat.core.Http
import app.localchat.core.text
import app.localchat.core.texts
import app.localchat.server.Models
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject

/**
 * One chat's browser: its [tab] in the browser process (named once, when it opens, so it stays the
 * same when the chat is saved under a new id), the [chat] it belongs to now, what the model has seen,
 * and the lines not yet saved to the server.
 */
private class Browsing(val tab: String, var chat: Chat, val messages: JSONArray, val vision: Boolean) {
    var unsaved = emptyList<Line>()
    val saving = Mutex()
}

/**
 * Something the browser may do only when the person says so: open [host] on their home network, or,
 * when [form] is given, send that form (what is filled in) to [host].
 */
class BrowserAsk(val host: String, val form: String?) {
    val answer = CompletableDeferred<Boolean>()
}

/** A browser that was closed, with what it said that the server doesn't have yet. */
class Closed(val chat: Chat, val unsaved: List<Line>)

/**
 * The chats that may use the browser on this phone, as the person allowed each one. A browser turn
 * runs here, not on the server: the server's model decides, the phone's browser acts, one turn at a
 * time per chat. Lines go to [onLine] as they come; [onTurnEnd] says when a turn is over. The
 * conversation is saved to the server by [save], as a new chat (see [Chats.saveLines]), so the chat's
 * id changes then. [onAsk] says when a turn waits for the person to allow something.
 */
class BrowserChats(
    private val session: Session,
    private val feedback: Feedback,
    private val scope: CoroutineScope,
    private val link: BrowserLink,
    private val onLine: (chat: String, Line) -> Unit,
    private val onAsk: (chat: String) -> Unit,
    private val onTurnEnd: (chat: String) -> Unit,
) {
    /** Each chat with the browser open, by its id now, to its tab. */
    private var tabs by mutableStateOf(emptyMap<String, String>())

    /** What each tab's browser is doing right now, while it works. */
    private var steps by mutableStateOf(emptyMap<String, String>())

    /** Tabs whose turn is running. */
    private var running by mutableStateOf(emptySet<String>())

    /** What each tab waits for the person to allow. */
    private var asks by mutableStateOf(emptyMap<String, BrowserAsk>())

    /** Tabs that may send forms without asking, until their browser closes. */
    private var sendsForms by mutableStateOf(emptySet<String>())

    private val sessions = mutableMapOf<String, Browsing>()
    private val turns = mutableMapOf<String, Job>()

    /** Chats with the browser open. */
    val open: Set<String> get() = tabs.keys

    fun isOpen(chat: String) = chat in tabs

    /** The tab of [chat]'s browser, for the live view. */
    fun tab(chat: String) = tabs[chat]

    /** What [chat]'s browser is doing now; null while it waits. */
    fun step(chat: String) = tabs[chat]?.let(steps::get)

    fun working(chat: String) = tabs[chat] in running

    /** What [chat]'s browser waits for the person to allow, if anything. */
    fun ask(chat: String) = tabs[chat]?.let(asks::get)

    fun asksForForms(chat: String) = tabs[chat] !in sendsForms

    /** Whether [chat]'s browser asks before it sends a form; not asking lasts until it closes. */
    fun askForForms(chat: String, on: Boolean) = tabs[chat]?.let { tab -> sendsForms = if (on) sendsForms - tab else sendsForms + tab }

    fun unsaved(chat: String) = of(chat)?.unsaved.orEmpty()

    /**
     * Opens [chat]'s browser with the conversation so far. Returns the ad blockers that failed to load
     * (the browser works without them); throws [BrowserError] when the browser itself can't start.
     */
    suspend fun start(chat: Chat, lines: List<Line>): List<String> {
        val model = chat.model.ifBlank { session.config.model }
        val vision = runCatching { Models.detailed(session.http).find { it.id == model }?.capabilities.orEmpty().any { "vision" in it.lowercase() || "multimodal" in it.lowercase() } }
            .getOrDefault(false)
        sessions[chat.id] = Browsing(chat.id, chat, BrowserAgent.start(lines), vision)
        tabs = tabs + (chat.id to chat.id)
        val opened = link.open(chat.id)
        opened.text("error").takeIf(String::isNotEmpty)?.let { close(chat.id); throw BrowserError(it) }
        return opened.texts("problems")
    }

    /** One browser turn: asks the model, carries out its browser steps, and repeats until it answers. A chat runs one turn at a time. */
    fun send(chat: String, text: String) {
        val state = of(chat) ?: return
        if (state.tab in running) return
        val mark = state.messages.length()
        state.messages.put(Completions.message("user", text))
        add(state, Line("user", text))
        running = running + state.tab
        turns[state.tab] = scope.launch {
            try {
                val settings = Chats.settings(session.http, state.chat.id)
                val agent = state.chat.agentId.takeIf(String::isNotEmpty)?.let { Agents.get(session.http, it).instructions }.orEmpty()
                state.messages.put(0, BrowserAgent.system(listOf(settings.systemPrompt, agent)))
                val answer = BrowserAgent.turn(
                    session.http, state.chat.model.ifBlank { session.config.model }, state.messages, settings, state.vision,
                    act = { tool, args -> act(state, tool, args) },
                    onStep = { steps = steps + (state.tab to it) },
                    onLine = { add(state, it) },
                )
                add(state, Line("assistant", answer))
            } catch (failure: Exception) {
                // A half-finished exchange would confuse the model next time: keep only the question.
                while (state.messages.length() > mark + 1) state.messages.remove(state.messages.length() - 1)
                if (failure !is CancellationException) feedback.fail(failure)
            } finally {
                steps = steps - state.tab
                running = running - state.tab
                onTurnEnd(state.chat.id)
            }
        }
    }

    /**
     * Has the browser do what the model asked. When it needs the person's yes first, this waits for it
     * and then has it done with that permission. Only the person can give one: whatever the model wrote
     * in its place is dropped.
     */
    private suspend fun act(state: Browsing, tool: String, args: JSONObject): JSONObject {
        if (tool !in BrowserAgent.names) return JSONObject().put("error", "There is no tool $tool.")
        val granted = JSONObject().put(Tab.FORMS, state.tab in sendsForms)
        var result = link.act(state.tab, tool, args.put(Tab.GRANTED, granted))
        while (true) {
            val ask = result.optJSONObject(Tab.ASK) ?: return result
            val url = ask.text("url")
            if (!allowed(state, BrowserAsk(ask.getString("host"), ask.text("form").takeIf { url.isEmpty() }))) return JSONObject().put("error", "the person said no")
            result = if (url.isEmpty()) link.act(state.tab, tool, args.put(Tab.GRANTED, granted.put(Tab.FORM, ask.getString("key"))))
            else link.act(state.tab, "browser_open", JSONObject().put("url", url).put(Tab.GRANTED, JSONObject().put(Tab.HOST, ask.getString("host"))))
        }
    }

    /** Shows [ask] and waits for the person's answer. */
    private suspend fun allowed(state: Browsing, ask: BrowserAsk): Boolean {
        val doing = steps[state.tab]
        asks = asks + (state.tab to ask)
        steps = steps + (state.tab to "Waiting for you")
        onAsk(state.chat.id)
        return try {
            ask.answer.await()
        } finally {
            asks = asks - state.tab
            steps = if (doing == null) steps - state.tab else steps + (state.tab to doing)
        }
    }

    /** Stops [chat]'s running browser turn; false when none was running. */
    fun stop(chat: String): Boolean = tabs[chat]?.let(turns::get)?.takeIf { it.isActive }?.cancel() != null

    /**
     * Saves what [chat]'s browser said meanwhile to the server, and returns the chat it goes on in
     * (a new id), or null when there was nothing to save. Lines written while it saves
     * wait for the next save.
     */
    suspend fun save(chat: String): Chat? {
        val state = of(chat) ?: return null
        return state.saving.withLock {
            val lines = state.unsaved.takeIf { it.isNotEmpty() } ?: return@withLock null
            val saved = Chats.saveLines(session.http, state.chat, lines, Instant.now().toString())
            state.unsaved = state.unsaved.drop(lines.size)
            tabs = tabs - state.chat.id + (saved.id to state.tab)
            state.chat = saved
            saved
        }
    }

    /** Closes [chat]'s browser and returns what was said meanwhile that isn't saved, for saving elsewhere. */
    fun close(chat: String): Closed? {
        val tab = tabs[chat] ?: return null
        turns.remove(tab)?.cancel()
        val state = sessions.remove(tab) ?: return null
        tabs = tabs - chat
        sendsForms = sendsForms - tab
        link.close(tab, last = tabs.isEmpty())
        return Closed(state.chat, state.unsaved)
    }

    /** Closes every browser, so the browser's process ends. */
    fun closeAll(): List<Closed> = tabs.keys.mapNotNull(::close)

    private fun of(chat: String) = tabs[chat]?.let(sessions::get)

    private fun add(state: Browsing, line: Line) {
        state.unsaved += line
        onLine(state.chat.id, line)
    }
}

/** Saves [closed] browsers' lines to [config]'s server (the one they belong to); returns the chats they are now. */
suspend fun saveClosed(http: Http, closed: List<Closed>): List<Chat> =
    closed.filter { it.unsaved.isNotEmpty() }.map { Chats.saveLines(http, it.chat, it.unsaved, Instant.now().toString()) }
