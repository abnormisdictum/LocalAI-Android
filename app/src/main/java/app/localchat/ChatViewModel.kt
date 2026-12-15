package app.localchat

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch

/**
 * Holds what the screen shows and turns user actions into server calls.
 * Chats live on the server: the phone keeps only the server address, key and chosen model.
 */
class ChatViewModel(app: Application) : AndroidViewModel(app) {
    private val settings = Settings(app)
    private var watch: Job? = null

    var config by mutableStateOf(settings.load()); private set
    var thinkTags by mutableStateOf(settings.loadThinkTags()); private set
    var devMode by mutableStateOf(settings.loadDevMode()); private set
    var access by mutableStateOf(Access.FULL); private set
    var models by mutableStateOf(emptyList<String>()); private set
    var chats by mutableStateOf(emptyList<Chat>()); private set
    var current by mutableStateOf<Chat?>(null); private set
    var lines by mutableStateOf(emptyList<Line>()); private set
    var agent by mutableStateOf<Agent?>(null); private set
    var busy by mutableStateOf(false); private set
    var error by mutableStateOf<String?>(null); private set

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
        attempt {
            access = Access.load(config)
            models = Models.installed(config)
            if (config.model !in models) models.firstOrNull()?.let(::selectModel)
            chats = Chats.list(config)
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
        attempt { lines = Chats.lines(config, chat.id) }
        follow(chat) {}
    }

    fun delete(chat: Chat) = attempt {
        Chats.delete(config, chat.id)
        if (current?.id == chat.id) newChat()
        chats = Chats.list(config)
    }

    fun send(text: String) {
        lines = lines + Line("user", text.trim())
        busy = true
        attempt {
            val chat = current ?: Chats.create(config, agent?.id).also { current = it }
            if (watch?.isActive == true) Chats.send(config, chat.id, text) else follow(chat) { Chats.send(config, chat.id, text) }
        }
    }

    fun stop() = current?.let { chat -> attempt { Chats.stop(config, chat.id) } }

    /** Picks the model for a new chat, or moves the open chat to it (its history stays). */
    fun chooseModel(model: String) {
        selectModel(model)
        current?.let { chat -> attempt { ChatEdits.switchModel(config, chat.id, model); current = chat.copy(model = model); chats = Chats.list(config) } }
    }

    fun rename(title: String) = current?.let { chat ->
        attempt { ChatEdits.rename(config, chat.id, title); current = chat.copy(title = title); chats = Chats.list(config) }
    }

    suspend fun chatSettings() = current?.let { ChatEdits.settings(config, it.id) } ?: ChatSettings()

    fun saveChatSettings(settings: ChatSettings) = current?.let { chat -> attempt { ChatEdits.saveSettings(config, chat.id, settings) } }

    /** Runs a turn command on the open chat; the live events bring the new reply, and the transcript is read again. */
    fun command(run: suspend (ServerConfig, String) -> Unit) = current?.let { chat ->
        attempt { run(config, chat.id); lines = Chats.lines(config, chat.id) }
    }

    /** Listens to a chat's live events; [onOpen] runs once listening, so its reply is never missed. */
    private fun follow(chat: Chat, onOpen: suspend () -> Unit) {
        watch?.cancel()
        watch = viewModelScope.launch {
            Chats.events(config, chat.id, onOpen)
                .catch { error = describe(it); busy = false }
                .collect(::apply)
        }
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
        chats = Chats.list(config)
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
