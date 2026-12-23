package app.localchat.browser

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.localchat.Feedback
import app.localchat.Session
import app.localchat.agents.Agents
import app.localchat.chat.Chat
import app.localchat.chat.Chats
import app.localchat.chat.Completions
import app.localchat.chat.ContextStats
import app.localchat.chat.Line
import app.localchat.core.BrowserError
import app.localchat.core.Errors
import app.localchat.core.Http
import app.localchat.core.Upload
import app.localchat.core.text
import app.localchat.core.texts
import app.localchat.core.tr
import app.localchat.files.FileWords
import app.localchat.files.Files
import app.localchat.phone.Deed
import app.localchat.phone.PhoneAction
import app.localchat.phone.PhoneHands
import app.localchat.phone.PhoneRules
import app.localchat.phone.PhoneTool
import app.localchat.server.Models
import java.io.File
import java.time.Instant
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject

/**
 * One chat that runs here: its [tab] (named once, when it starts, so it stays the same when the chat
 * is saved under a new id; it names the tab in the browser process too), the [chat] it is now, what
 * the model has seen, and the lines not yet saved to the server.
 */
private class Running(val tab: String, var chat: Chat, val messages: JSONArray, val vision: Boolean) {
    var unsaved = emptyList<Line>()
    val saving = Mutex()
}

/** Something a turn here may do only when the person says so. */
sealed interface LocalAsk

/** The browser wants to open [host] on the home network, or, when [form] is given, send that form (what is filled in) to [host]. */
class BrowserAsk(val host: String, val form: String?) : LocalAsk {
    val answer = CompletableDeferred<Boolean>()
}

/** The model wants [action] done on the phone. The answer is the action as the person wants it, or null for no. */
class PhoneAsk(val action: PhoneAction) : LocalAsk {
    val answer = CompletableDeferred<PhoneAction?>()
}

/** A page offers the file [name] of [size] bytes (0 when it doesn't say), from [host], to be kept on the person's server. */
class FileAsk(val name: String, val size: Long, val host: String) : LocalAsk {
    val answer = CompletableDeferred<Boolean>()
}

/** A chat that stopped running here, with what was said that the server doesn't have yet. */
class Closed(val chat: Chat, val unsaved: List<Line>)

/**
 * The chats that may use this phone or a browser on it, as the person allowed each one. Their turns
 * run here, not on the server: the server's model decides, the phone acts, one turn at a time per chat. Lines go to [onLine] as they come; [onTurnEnd] says when a turn
 * is over, with the answer or what went wrong, or null when it was stopped. The
 * conversation is saved to the server by [save], as a new chat (see [Chats.saveLines]), so the chat's
 * id changes then. [onAsk] says when a turn waits for the person to allow something, and [onClose] when
 * they closed a chat's browser on its page.
 */
class LocalChats(
    private val session: Session,
    private val feedback: Feedback,
    private val scope: CoroutineScope,
    private val link: BrowserLink,
    private val rules: PhoneRules,
    private val hands: PhoneHands,
    private val onLine: (chat: String, Line) -> Unit,
    private val onAsk: (chat: String) -> Unit,
    private val onTurnEnd: (chat: Chat, words: String?) -> Unit,
    private val onClose: (chat: String) -> Unit,
) {
    /** Each chat that runs here, by its id now, to its tab. */
    private var tabs by mutableStateOf(emptyMap<String, String>())

    /** Tabs that have the browser. */
    private var browsers by mutableStateOf(emptySet<String>())

    /** What each tab's chat may ask the phone for. */
    private var phones by mutableStateOf(emptyMap<String, Set<PhoneTool>>())

    /** What each tab is doing right now, while it works. */
    private var steps by mutableStateOf(emptyMap<String, String>())

    /** The answer each tab's chat is writing now, as far as it has come. */
    private var words by mutableStateOf(emptyMap<String, String>())

    /** How full each tab's context is, as its requests here said. */
    private var stats by mutableStateOf(emptyMap<String, ContextStats>())

    /** Tabs whose turn is running. */
    private var running by mutableStateOf(emptySet<String>())

    /** What each tab waits for the person to allow. */
    private var asks by mutableStateOf(emptyMap<String, LocalAsk>())

    /** Tabs that may send forms without asking, until their browser closes. */
    private var sendsForms by mutableStateOf(emptySet<String>())

    /** Tabs the person took over, until they give them back. */
    private var held by mutableStateOf(emptyMap<String, CompletableDeferred<Unit>>())

    /** What each tab's pages offer to keep, until the person answers; and what came of it, until the model hears. */
    private var files by mutableStateOf(emptyMap<String, FileAsk>())
    private val kept = mutableMapOf<String, Deferred<JSONObject>>()

    private val sessions = mutableMapOf<String, Running>()
    private val turns = mutableMapOf<String, Job>()

    init {
        link.search = session::search
        link.onNews = { what, tab, on, details ->
            when (what) {
                BrowserService.STOP -> turns[tab]?.cancel()
                BrowserService.HOLD -> hold(tab, on)
                BrowserService.FILE -> offered(tab, FileAsk(details.text("name"), details.optLong("size"), details.text("host")))
                BrowserService.KEEP -> files[tab]?.answer?.complete(on)
                BrowserService.END -> sessions[tab]?.let { turns[tab]?.cancel(); onClose(it.chat.id) }
            }
        }
        link.onDied = { held.keys.forEach { hold(it, false) } }
        LocalWork.onStop = { turns.values.forEach(Job::cancel) }
    }

    private fun hold(tab: String, on: Boolean) {
        if (on == tab in held) return
        held[tab]?.complete(Unit)
        held = if (on) held + (tab to CompletableDeferred()) else held - tab
    }

    /** Chats that run here. */
    val open: Set<String> get() = tabs.keys

    /** Those of them with the browser open. */
    val browsing: Set<String> get() = tabs.filterValues { it in browsers }.keys

    fun isOpen(chat: String) = chat in tabs

    /** What [chat] may ask the phone for. */
    fun phone(chat: String) = tabs[chat]?.let(phones::get).orEmpty()

    /** The tab of [chat]'s browser, for the live view. */
    fun tab(chat: String) = tabs[chat]

    /** What [chat] is doing here now; null while it waits. */
    fun step(chat: String) = tabs[chat]?.let(steps::get)

    /** The answer being written in [chat] here, as a line of its own; none while there are no words yet. */
    fun writing(chat: String): List<Line> = listOfNotNull(tabs[chat]?.let(words::get)?.let { Line("assistant", it) })

    /** The figures of [chat]'s context, without the window, which only the server knows; null when it doesn't run here. */
    fun stats(chat: String) = tabs[chat]?.let(stats::get)

    fun working(chat: String) = tabs[chat] in running

    /** What [chat] waits for the person to allow, if anything. */
    fun ask(chat: String) = tabs[chat]?.let { asks[it] ?: files[it] }

    fun asksForForms(chat: String) = tabs[chat] !in sendsForms

    /** Whether [chat]'s browser asks before it sends a form; not asking lasts until it closes. */
    fun askForForms(chat: String, on: Boolean) = tabs[chat]?.let { tab -> sendsForms = if (on) sendsForms - tab else sendsForms + tab }

    fun unsaved(chat: String) = of(chat)?.unsaved.orEmpty()

    /**
     * Opens [chat]'s browser with the conversation so far. Returns the ad blockers that failed to load
     * (the browser works without them); throws [BrowserError] when the browser itself can't start.
     */
    suspend fun start(chat: Chat, lines: List<Line>): List<String> {
        val state = begin(chat, lines)
        browsers = browsers + state.tab
        val opened = link.open(state.tab)
        opened.text("error").takeIf(String::isNotEmpty)?.let { closeBrowser(state.chat.id); throw BrowserError(it) }
        return opened.texts("problems")
    }

    /** Lets [chat], with the conversation so far, ask the phone for [tools], and nothing else. */
    suspend fun allow(chat: Chat, lines: List<Line>, tools: Set<PhoneTool>) {
        val state = begin(chat, lines)
        phones = phones + (state.tab to tools)
    }

    /** Has [chat] run here from now on. */
    private suspend fun begin(chat: Chat, lines: List<Line>): Running = of(chat.id) ?: run {
        val model = chat.model.ifBlank { session.config.model }
        val vision = runCatching { Models.detailed(session.http).find { it.id == model }?.capabilities.orEmpty().any { "vision" in it.lowercase() || "multimodal" in it.lowercase() } }
            .getOrDefault(false)
        Running(chat.id, chat, BrowserAgent.start(lines), vision).also {
            sessions[chat.id] = it
            stats = stats + (chat.id to ContextStats())
            tabs = tabs + (chat.id to chat.id)
        }
    }

    /** One turn: asks the model, carries out its steps, and repeats until it answers. A chat runs one turn at a time. */
    fun send(chat: String, text: String) {
        val state = of(chat) ?: return
        if (state.tab in running) return
        val mark = state.messages.length()
        // The time goes with the message, not into the instructions: those stay the same, so the server needn't read the whole chat again.
        val now = ZonedDateTime.now().format(DateTimeFormatter.ofPattern("EEEE d MMMM yyyy, HH:mm (VV)", Locale.ENGLISH))
        // A file the person kept while no answer was being written.
        val file = kept[state.tab]?.takeIf { it.isCompleted && !it.isCancelled }?.let { kept.remove(state.tab)?.getCompleted() }
        state.messages.put(Completions.message("user", "$text\n\n(Sent $now)" + file?.let { "\n\n(Meanwhile a page offered a file: ${BrowserAgent.forModel(it)})" }.orEmpty()))
        add(state, Line("user", text))
        running = running + state.tab
        link.work(state.tab, true)
        LocalWork.tell(state.tab, state.chat, tr("Thinking"))
        turns[state.tab] = scope.launch {
            var end: String? = null
            try {
                val settings = Chats.settings(session.http, state.chat.id)
                val agent = state.chat.agentId.takeIf(String::isNotEmpty)?.let { Agents.get(session.http, it).instructions }.orEmpty()
                val browser = state.tab in browsers
                val phone = phones[state.tab].orEmpty() intersect rules.allowed()
                val how = listOf(if (browser) BrowserAgent.instructions else "", if (phone.isEmpty()) "" else PhoneAction.INSTRUCTIONS)
                val quick = browser && session.quickSteps && settings.reasoningEffort.isBlank()
                state.messages.put(0, BrowserAgent.system(how + settings.systemPrompt + agent))
                val answer = BrowserAgent.turn(
                    session.http, state.chat.model.ifBlank { session.config.model }, state.messages,
                    if (quick) settings.copy(reasoningEffort = "low") else settings,
                    tools = JSONArray((if (browser) BrowserAgent.tools(state.vision) else emptyList()) + PhoneAction.tools(phone)),
                    act = { tool, args -> act(state, tool, args) },
                    onStep = { doing(state, it) },
                    onWords = { words = if (it.isEmpty()) words - state.tab else words + (state.tab to it) },
                    onLine = { add(state, it) },
                    onUsage = { used -> stats[state.tab]?.let { stats = stats + (state.tab to it + used) } },
                    timed = browser && session.devMode,
                )
                words = words - state.tab
                add(state, Line("assistant", answer))
                end = answer
            } catch (failure: Exception) {
                // A half-finished exchange would confuse the model next time: keep only the question.
                while (state.messages.length() > mark + 1) state.messages.remove(state.messages.length() - 1)
                if (failure !is CancellationException) {
                    feedback.fail(failure)
                    end = Errors.plain(failure)
                }
            } finally {
                steps = steps - state.tab
                words = words - state.tab
                running = running - state.tab
                hold(state.tab, false)
                link.work(state.tab, false)
                LocalWork.done(state.tab)
                onTurnEnd(state.chat, end)
            }
        }
    }

    /**
     * Has the browser do what the model asked. When it needs the person's yes first, this waits for it
     * and then has it done with that permission. Only the person can give one: whatever the model wrote
     * in its place is dropped.
     */
    private suspend fun act(state: Running, tool: String, args: JSONObject): JSONObject {
        PhoneAction.owner(tool)?.let { return use(state, it, tool, args) }
        if (tool !in BrowserAgent.names || state.tab !in browsers) return JSONObject().put("error", "There is no tool $tool.")
        held[state.tab]?.let { return afterPerson(state, it) }
        val granted = JSONObject().put(Tab.FORMS, state.tab in sendsForms)
        val step = BrowserAgent.doing(tool, args)
        var result = link.act(state.tab, tool, args.put(Tab.GRANTED, granted), step)
        while (true) {
            val ask = result.optJSONObject(Tab.ASK) ?: return withFile(state, result)
            val url = ask.text("url")
            val question = BrowserAsk(ask.getString("host"), ask.text("form").takeIf { url.isEmpty() })
            if (!waiting(state, question, question.answer)) return JSONObject().put("error", "the person said no")
            result = if (url.isEmpty()) link.act(state.tab, tool, args.put(Tab.GRANTED, granted.put(Tab.FORM, ask.getString("key"))), step)
            else link.act(state.tab, "browser_open", JSONObject().put("url", url).put(Tab.GRANTED, JSONObject().put(Tab.HOST, ask.getString("host"))), step)
        }
    }

    /** Adds to [result] what came of a file that a page offered, once the person answered. */
    private suspend fun withFile(state: Running, result: JSONObject): JSONObject {
        val file = kept[state.tab] ?: return result
        val before = steps[state.tab].orEmpty()
        doing(state, tr("Waiting for you"))
        val came = file.await()
        kept -= state.tab
        doing(state, before)
        came.remove("screenshot")?.let { result.put("screenshot", it) }
        return result.put("file", came)
    }

    /** A page in [tab] offers a file: the person is asked in the chat, whether or not an answer is being written. */
    private fun offered(tab: String, ask: FileAsk) {
        val state = sessions[tab] ?: return
        files = files + (tab to ask)
        kept[tab] = scope.async {
            try {
                val wanted = ask.answer.await()
                files = files - tab
                keep(state, ask, wanted)
            } finally {
                files = files - tab
            }
        }
        onAsk(state.chat.id)
    }

    /** Puts the file on the server, when it is [wanted]; what came of it, with what the file says. */
    private suspend fun keep(state: Running, ask: FileAsk, wanted: Boolean): JSONObject = try {
        val limit = if (wanted) Files.list(session.http, Files.HOME).limit else 0
        check(limit == 0L || ask.size <= limit) { tr("It is larger than your server takes ({} MB).", limit shr 20) }
        val fetched = link.act(state.tab, Pages.KEEP, JSONObject().put("keep", wanted).put("limit", limit))
        fetched.text("error").takeIf(String::isNotEmpty)?.let { error(it) }
        if (!wanted) JSONObject().put("name", ask.name).put("error", "The user doesn't want to keep it.") else File(fetched.getString("path")).let { copy ->
            try {
                val path = Files.upload(session.http, FOLDER, Upload(copy.name, Files.mime(copy.name), copy.length(), copy::inputStream), limit, replace = false)
                if (state.tab !in running) feedback.notice = tr("Saved “{}” in the folder “Browser” on your server.", Files.name(path))
                val words = FileWords.of(session.http, path, copy)
                JSONObject().put("saved_as", path).put("text", words.ifEmpty { "(Its text can't be read here.)" })
                    .apply { if (words.isEmpty() && state.vision) FileWords.picture(copy).takeIf(String::isNotEmpty)?.let { put("screenshot", it) } }
            } finally {
                Handed.done(copy)
            }
        }
    } catch (stopped: CancellationException) {
        throw stopped
    } catch (failure: Exception) {
        feedback.fail(failure)
        JSONObject().put("name", ask.name).put("error", failure.message ?: "It couldn't be kept.")
    }

    /** Waits until the person gives the page back, and then shows it to the model instead of doing its step: the page may be another one now. */
    private suspend fun afterPerson(state: Running, back: CompletableDeferred<Unit>): JSONObject {
        val before = steps[state.tab].orEmpty()
        doing(state, tr("You have the page"))
        back.await()
        doing(state, before)
        return link.act(state.tab, "browser_look", JSONObject()).put("done", tr("You used the page")).put(Tab.CHANGED, true)
            .put("note", "The user took over the page meanwhile, and your step was not done. This is the page now.")
    }

    /** Notes what [state] is doing, for the chat and the notification. */
    private fun doing(state: Running, step: String) {
        steps = steps + (state.tab to step)
        LocalWork.tell(state.tab, state.chat, step)
    }

    /** Shows what the model asks of the phone as a card, and does it as the person then wants it. */
    private suspend fun use(state: Running, kind: PhoneTool, tool: String, args: JSONObject): JSONObject {
        if (kind !in phones[state.tab].orEmpty() || kind !in rules.allowed()) return JSONObject().put("error", "The user doesn't let this chat use that.")
        return try {
            val question = PhoneAsk(PhoneAction.of(tool, args))
            val action = waiting(state, question, question.answer) ?: return JSONObject().put("error", "the person said no")
            hands.act(action).also { result -> result.text("done").takeIf(String::isNotEmpty)?.let { rules.note(Deed(it, state.chat.title, System.currentTimeMillis())) } }
        } catch (wrong: IllegalArgumentException) {
            JSONObject().put("error", wrong.message)
        } catch (_: SecurityException) {
            JSONObject().put("error", "Android doesn't let the app do that.")
        }
    }

    /** Shows [ask] and waits for the person's [answer]. */
    private suspend fun <T> waiting(state: Running, ask: LocalAsk, answer: CompletableDeferred<T>): T {
        val doing = steps[state.tab]
        asks = asks + (state.tab to ask)
        doing(state, tr("Waiting for you"))
        onAsk(state.chat.id)
        return try {
            answer.await()
        } finally {
            asks = asks - state.tab
            if (doing == null) steps = steps - state.tab else doing(state, doing)
        }
    }

    /** Stops [chat]'s turn here; false when none was running. */
    fun stop(chat: String): Boolean = tabs[chat]?.let(turns::get)?.takeIf { it.isActive }?.cancel() != null

    /**
     * Saves what was said in [chat] here meanwhile to the server, and returns the chat it goes on in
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
            steps[state.tab]?.let { doing(state, it) } // so the notification leads to the chat it is now
            saved
        }
    }

    /** Closes [chat]'s browser. It goes on running here only while it may use the phone. */
    fun closeBrowser(chat: String) {
        val tab = tabs[chat] ?: return
        if (phones[tab].isNullOrEmpty()) { close(chat); return }
        turns[tab]?.cancel()
        shut(tab)
    }

    private fun shut(tab: String) {
        if (tab !in browsers) return
        browsers = browsers - tab
        sendsForms = sendsForms - tab
        kept.remove(tab)?.cancel()
        link.close(tab, last = browsers.isEmpty())
    }

    /** Has [chat] stop running here; returns what was said meanwhile that isn't saved, for saving elsewhere. */
    fun close(chat: String): Closed? {
        val tab = tabs[chat] ?: return null
        turns.remove(tab)?.cancel()
        val state = sessions.remove(tab) ?: return null
        tabs = tabs - chat
        phones = phones - tab
        stats = stats - tab
        shut(tab)
        return Closed(state.chat, state.unsaved)
    }

    /** Ends every chat that runs here, so the browser's process ends too. */
    fun closeAll(): List<Closed> = tabs.keys.mapNotNull(::close)

    private fun of(chat: String) = tabs[chat]?.let(sessions::get)

    private fun add(state: Running, line: Line) {
        state.unsaved += line
        onLine(state.chat.id, line)
    }

    private companion object {
        /** Where kept files go on the server. */
        const val FOLDER = "/Browser"
    }
}

/** Saves the lines of [closed] chats to [config]'s server (the one they belong to); returns the chats they are now. */
suspend fun saveClosed(http: Http, closed: List<Closed>): List<Chat> =
    closed.filter { it.unsaved.isNotEmpty() }.map { Chats.saveLines(http, it.chat, it.unsaved, Instant.now().toString()) }
