package app.localchat

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.localchat.browser.BrowserAgent
import app.localchat.browser.BrowserLink
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import java.time.Instant

/** How many times in a row the live stream may drop before the app gives up and says so. */
private const val MAX_RECONNECTS = 5
private const val POLL_MS = 3_000L

/** A chat whose browser is open: what the model has seen so far, and lines not yet saved to the server. */
private class Browsing(val messages: JSONArray, val vision: Boolean, var unsaved: List<Line> = emptyList())

/**
 * Holds what the screen shows and turns user actions into server calls.
 * Chats live on the server: the phone keeps only the server address, key and chosen model.
 */
class ChatViewModel(app: Application) : AndroidViewModel(app) {
    private val settings = Settings(app)
    private var watch: Job? = null
    private val browserTurns = mutableMapOf<String, Job>()
    private val browser = BrowserLink(app)
    private val browsing = mutableMapOf<String, Browsing>()

    var config by mutableStateOf(settings.load()); private set
    var thinkTags by mutableStateOf(settings.loadThinkTags()); private set
    var devMode by mutableStateOf(settings.loadDevMode()); private set
    var access by mutableStateOf(Access.FULL); private set

    /** The server's name, logo and colours; LocalAI's own until the server says otherwise. */
    var branding by mutableStateOf(Branding()); private set
    var models by mutableStateOf(emptyList<String>()); private set
    var chats by mutableStateOf(emptyList<Chat>()); private set

    /** Chats whose reply finished while the person was elsewhere: a green dot until they open them. */
    var unread by mutableStateOf(emptySet<String>()); private set

    /** Reads the chat list again while any chat is working, so the side panel sees replies finish. */
    private var poll: Job? = null
    var current by mutableStateOf<Chat?>(null); private set
    var lines by mutableStateOf(emptyList<Line>()); private set
    var agent by mutableStateOf<Agent?>(null); private set
    var busy by mutableStateOf(false); private set
    var error by mutableStateOf<String?>(null); private set

    /** A note that isn't an error (shown until the next action), such as a browser extension that didn't load. */
    var notice by mutableStateOf<String?>(null); private set

    /** Chats the person has let use the browser, and what it is doing right now (empty when idle). */
    var browserChats by mutableStateOf(emptySet<String>()); private set

    /** True while [chat]'s model is answering: on the server, in the phone's browser, or in the open chat. */
    fun working(chat: Chat) = chat.running || chat.id in browserSteps || (chat.id == current?.id && busy)

    /**
     * Loads the chat list. A chat that was working and now is not, and is not the one on screen, is
     * marked unread. While any chat works, the list is read again every few seconds.
     */
    private suspend fun refreshChats() {
        val fresh = Chats.list(config)
        val stillRunning = fresh.filter { it.running }.map { it.id }.toSet()
        unread = unread + (chats.filter { it.running && it.id !in stillRunning && it.id != current?.id }.map { it.id })
        chats = fresh
        if (stillRunning.isNotEmpty() && poll?.isActive != true) poll = viewModelScope.launch {
            while (chats.any { it.running }) {
                delay(POLL_MS)
                runCatching { refreshChats() }
            }
        }
    }

    /** Chats this session has already tried to name. */
    private val titled = mutableSetOf<String>()
    var browserSteps by mutableStateOf(emptyMap<String, String>()); private set

    init {
        refresh()
    }

    fun saveConfig(baseUrl: String, apiKey: String, headers: String) {
        updateConfig(config.copy(baseUrl = baseUrl.trim(), apiKey = apiKey.trim(), headers = headers.trim()))
        refresh()
    }

    fun saveThinkTags(open: String, close: String) {
        thinkTags = ThinkTags(open.trim(), close.trim())
        settings.saveThinkTags(thinkTags)
    }

    fun saveDevMode(on: Boolean) {
        devMode = on
        settings.saveDevMode(on)
    }

    fun selectModel(model: String) = updateConfig(config.copy(model = model))

    /** Reloads what the user may do, the model list and the chat list from the server. */
    fun refresh() {
        if (config.baseUrl.isBlank()) return
        viewModelScope.launch { runCatching { Brandings.load(config) }.onSuccess { branding = it } }
        attempt {
            access = Access.load(config)
            models = Models.installed(config)
            if (config.model !in models) models.firstOrNull()?.let(::selectModel)
            refreshChats()
        }
    }

    /** Starts a fresh chat; with an agent, the first message goes to that saved agent. */
    fun newChat(agent: Agent? = null) {
        watch?.cancel()
        this.agent = agent
        current = null
        lines = emptyList()
        busy = false
    }

    fun open(chat: Chat) {
        newChat()
        current = chat
        unread = unread - chat.id
        busy = browserTurns[chat.id]?.isActive == true
        attempt { lines = Chats.lines(config, chat.id) + browsing[chat.id]?.unsaved.orEmpty() }
        follow(chat) {}
    }

    fun delete(chat: Chat) = attempt {
        if (chat.id in browserChats) closeBrowser(chat, save = false)
        Chats.delete(config, chat.id)
        if (current?.id == chat.id) newChat()
        refreshChats()
    }

    fun send(text: String) {
        notice = null
        current?.takeIf { it.id in browserChats }?.let { return browserSend(it, text.trim()) }
        lines = lines + Line("user", text.trim())
        busy = true
        attempt {
            val chat = current ?: Chats.create(config, agent?.id).also { current = it }
            if (watch?.isActive == true) Chats.send(config, chat.id, text) else follow(chat) { Chats.send(config, chat.id, text) }
            refreshChats()
        }
    }

    fun stop() {
        current?.let { browserTurns[it.id] }?.takeIf { it.isActive }?.let { return it.cancel() }
        current?.let { chat -> attempt { Chats.stop(config, chat.id) } }
    }

    /**
     * Lets this chat use the browser, as the person allowed. A new chat is first created on the server,
     * so the conversation has somewhere to be saved. The browser opens straight away.
     */
    fun startBrowser() = attempt {
        notice = null
        val chat = current ?: Chats.create(config, agent?.id).also { current = it; refreshChats() }
        val model = chat.model.ifBlank { config.model }
        val vision = runCatching { Models.detailed(config).find { it.id == model }?.capabilities.orEmpty().any { "vision" in it.lowercase() || "multimodal" in it.lowercase() } }.getOrDefault(false)
        browsing[chat.id] = Browsing(BrowserAgent.start(lines), vision)
        browserChats = browserChats + chat.id
        val opened = browser.open(chat.id)
        opened.optString("error").takeIf(String::isNotEmpty)?.let { closeBrowser(chat, save = false); throw BrowserError(it) }
        // The browser works without an ad blocker that failed to load; say so, with the reason in developer mode.
        Json.strings(opened.optJSONArray("problems")).takeIf { it.isNotEmpty() }?.let { problems ->
            notice = listOfNotNull("Ad blocking is partly off in this browser: some blockers couldn't load.", problems.joinToString("\n").takeIf { devMode }).joinToString("\n")
        }
    }

    /** Closes this chat's browser and saves what was said meanwhile to the server's copy of the chat. */
    fun closeBrowser() = current?.let { closeBrowser(it, save = true) }

    private fun closeBrowser(chat: Chat, save: Boolean) {
        browserTurns.remove(chat.id)?.cancel()
        val state = browsing.remove(chat.id) ?: return
        browserChats = browserChats - chat.id
        browser.close(chat.id, last = browserChats.isEmpty())
        if (save && state.unsaved.isNotEmpty()) attempt {
            val saved = ChatEdits.saveLines(config, chat, state.unsaved, Instant.now().toString())
            refreshChats()
            if (current?.id == chat.id) open(saved)
        }
    }

    /** One browser turn, run on the phone: the server's model reads the page and says what to do next. */
    private fun browserSend(chat: Chat, text: String) {
        val state = browsing.getValue(chat.id)
        val mark = state.messages.length()
        state.messages.put(BrowserAgent.message("user", text))
        addLine(chat, Line("user", text))
        busy = true
        browserTurns[chat.id] = viewModelScope.launch {
            runCatching {
                BrowserAgent.turn(
                    config, chat.model.ifBlank { config.model }, state.messages, state.vision,
                    act = { tool, args -> browser.act(chat.id, tool, args) },
                    onStep = { browserSteps = browserSteps + (chat.id to it) },
                    onLine = { addLine(chat, it) },
                )
            }.onSuccess { addLine(chat, Line("assistant", it)) }.onFailure {
                // A half-finished exchange would confuse the model next time: keep only the question.
                while (state.messages.length() > mark + 1) state.messages.remove(state.messages.length() - 1)
                if (it !is CancellationException) error = describe(it)
            }
            if (current?.id == chat.id) busy = false else unread = unread + chat.id
            browserSteps = browserSteps - chat.id
        }
    }

    private fun addLine(chat: Chat, line: Line) {
        browsing[chat.id]?.let { it.unsaved += line }
        if (current?.id == chat.id) lines = lines + line
    }

    override fun onCleared() {
        browserChats.forEach { browser.close(it, last = false) }
        if (browserChats.isNotEmpty()) browser.close("", last = true)
    }

    /** Picks the model for a new chat, or moves the open chat to it (its history stays). */
    fun chooseModel(model: String) {
        selectModel(model)
        current?.let { chat -> attempt { ChatEdits.switchModel(config, chat.id, model); current = chat.copy(model = model); refreshChats() } }
    }

    fun rename(title: String) = current?.let { rename(it, title) }

    fun rename(chat: Chat, title: String) = attempt {
        ChatEdits.rename(config, chat.id, title)
        if (current?.id == chat.id) current = current?.copy(title = title)
        refreshChats()
    }

    /** A title for [chat] written by its model, for the rename dialog. */
    suspend fun suggestTitle(chat: Chat) = Titles.suggest(config, chat.model.ifBlank { config.model }, Chats.lines(config, chat.id))

    /** Copies a whole chat into a new one, and opens it. */
    fun duplicate(chat: Chat) = attempt {
        val copy = ChatEdits.fork(config, chat.id, null)
        refreshChats()
        open(copy)
    }

    /** Names a chat after what it is about once its first reply is in; tried once per chat, and never over a name the person chose. */
    private fun autoTitle(chat: Chat, lines: List<Line>) {
        val first = lines.firstOrNull { it.role == "user" }?.text ?: return
        if (chat.id in titled || lines.none { it.role == "assistant" } || !Titles.isPlaceholder(chat.title, first)) return
        titled += chat.id
        viewModelScope.launch {
            runCatching { Titles.suggest(config, chat.model.ifBlank { config.model }, lines) }
                .getOrNull()?.takeIf(String::isNotEmpty)
                ?.let { title -> runCatching { ChatEdits.rename(config, chat.id, title) }.onSuccess { renamed(chat, title) } }
        }
    }

    private suspend fun renamed(chat: Chat, title: String) {
        if (current?.id == chat.id) current = current?.copy(title = title)
        runCatching { refreshChats() }.onFailure { chats = chats.map { if (it.id == chat.id) it.copy(title = title) else it } }
    }

    suspend fun chatSettings() = current?.let { ChatEdits.settings(config, it.id) } ?: ChatSettings()

    fun saveChatSettings(settings: ChatSettings) = current?.let { chat -> attempt { ChatEdits.saveSettings(config, chat.id, settings) } }

    /** Sends an edited version of one of your messages; the chat runs again from it. */
    fun edit(line: Line, text: String) = current?.let { chat ->
        val at = lines.indexOf(line).takeIf { it >= 0 } ?: return@let
        lines = lines.take(at) + line.copy(text = text.trim())
        busy = true
        attempt { ChatEdits.edit(config, chat.id, line.seq, text.trim()) }
    }

    /** Writes the last reply again: what came after your last message goes, and a new turn starts. */
    fun regenerate() = current?.let { chat ->
        lines = lines.take(lines.indexOfLast { it.role == "user" } + 1)
        busy = true
        attempt { ChatEdits.regenerate(config, chat.id) }
    }

    /** Copies the chat up to [line] into a new chat, and opens it. */
    fun fork(line: Line) = current?.let { chat ->
        attempt {
            val copy = ChatEdits.fork(config, chat.id, line.seq)
            refreshChats()
            open(copy)
            notice = "This is a copy of the chat up to that message. The original is unchanged."
        }
    }

    /** Runs a turn command on the open chat; the live events bring the new reply, and the transcript is read again. */
    fun command(run: suspend (ServerConfig, String) -> Unit) = current?.let { chat ->
        attempt { run(config, chat.id); lines = Chats.lines(config, chat.id) }
    }

    /** Listens to a chat's live events; [onOpen] runs once listening, so its reply is never missed. */
    /**
     * The live stream stays open between turns, so the phone sleeping or a network switch drops it now
     * and then ("Software caused connection abort"). That is not the person's problem: reconnect
     * quietly and resume after the last event received; the server replays what was missed, or says
     * "resync" when it can't, and only then is the transcript read again. Speak up only when the server
     * refuses, or a reply is waiting and the connection can't come back.
     */
    private fun follow(chat: Chat, onOpen: suspend () -> Unit) {
        watch?.cancel()
        watch = viewModelScope.launch {
            var opened = false
            var failures = 0
            var last = ""
            while (true) {
                val dropped = runCatching {
                    Chats.events(config, chat.id, after = last) {
                        failures = 0
                        when {
                            !opened -> {
                                opened = true
                                // Sent once only, even if the stream reconnects later.
                                runCatching { onOpen() }.onFailure { error = describe(it); busy = false }
                            }
                            last.isEmpty() -> catchUp(chat) // no turn was running: nothing to replay, but one may have run meanwhile
                        }
                    }.collect { event ->
                        if (event.id.isNotEmpty()) last = event.id
                        if (event.kind == "resync") catchUp(chat) else apply(event)
                    }
                }.exceptionOrNull()
                if (dropped is CancellationException) throw dropped
                if (dropped is ServerError || ++failures > MAX_RECONNECTS) {
                    if (dropped != null && (busy || dropped is ServerError)) error = describe(dropped)
                    busy = false
                    return@launch
                }
                delay(1_000L * failures)
            }
        }
    }

    /** When missed events can't be replayed: the transcript as the server has it. */
    private suspend fun catchUp(chat: Chat) {
        lines = Chats.lines(config, chat.id)
        if (busy && lines.lastOrNull()?.role != "user") busy = false
    }

    private fun apply(event: ChatEvent) {
        when (event.kind) {
            "turn_start" -> busy = true
            "text" -> lines = lines.extend("assistant", event.text)
            "reasoning" -> lines = lines.extend("reasoning", event.text)
            "tool_start" -> lines = lines + Line("tool", event.text)
            "error" -> error = event.text
            "turn_end", "cleared", "compacted" -> current?.let(::reload)
        }
    }

    /** At the end of a turn the server's transcript replaces the streamed copy. */
    private fun reload(chat: Chat) = attempt {
        lines = Chats.lines(config, chat.id)
        busy = false
        refreshChats()
        chats.firstOrNull { it.id == chat.id }?.let { autoTitle(it, lines) }
    }

    private fun updateConfig(newConfig: ServerConfig) {
        config = newConfig
        settings.save(newConfig)
    }

    /** Runs a server call, showing its failure instead of crashing. */
    private fun attempt(block: suspend () -> Unit) = viewModelScope.launch {
        runCatching { block() }
            .onSuccess { error = null }
            .onFailure { error = describe(it); busy = false }
    }

    private fun describe(throwable: Throwable) = Errors.describe(throwable, detail = devMode)
}
