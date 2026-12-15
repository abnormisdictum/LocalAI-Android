package app.localchat

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

/** Holds what the screen shows and turns user actions into calls to Api, Settings and Store. */
class ChatViewModel(app: Application) : AndroidViewModel(app) {
    private val settings = Settings(app)
    private val store = Store(app)
    private var reply: Job? = null

    var config by mutableStateOf(settings.load()); private set
    var models by mutableStateOf(emptyList<String>()); private set
    var conversations by mutableStateOf(store.list()); private set
    var current by mutableStateOf(emptyConversation()); private set
    var busy by mutableStateOf(false); private set
    var error by mutableStateOf<String?>(null); private set

    init {
        loadModels()
    }

    fun saveConfig(baseUrl: String, apiKey: String) {
        updateConfig(config.copy(baseUrl = baseUrl.trim(), apiKey = apiKey.trim()))
        loadModels()
    }

    fun selectModel(model: String) = updateConfig(config.copy(model = model))

    fun loadModels() {
        if (config.baseUrl.isBlank()) return
        viewModelScope.launch {
            runCatching { withContext(Dispatchers.IO) { Api.models(config) } }
                .onSuccess { models = it; error = null; pickDefaultModel() }
                .onFailure { error = describe(it) }
        }
    }

    fun send(text: String) {
        current = current.titledFrom(text).plus(Message("user", text.trim()))
        val history = current.messages
        current = current.plus(Message("assistant", ""))
        busy = true
        error = null
        reply = viewModelScope.launch {
            Api.chat(config, history)
                .catch { error = describe(it) }
                .onCompletion { busy = false; persist() }
                .collect { current = current.appendToLast(it) }
        }
    }

    fun stop() = reply?.cancel()

    fun newChat() = switchTo(emptyConversation())

    fun open(conversation: Conversation) = switchTo(conversation)

    fun delete(conversation: Conversation) = viewModelScope.launch {
        if (current.id == conversation.id) switchTo(emptyConversation()).join()
        store.delete(conversation.id)
        conversations = store.list()
    }

    /** Lets a running reply finish saving before another conversation is shown. */
    private fun switchTo(conversation: Conversation) = viewModelScope.launch {
        reply?.cancelAndJoin()
        current = conversation
    }

    private fun persist() {
        if (current.messages.isEmpty()) return
        store.save(current)
        conversations = store.list()
    }

    private fun pickDefaultModel() {
        if (config.model !in models) models.firstOrNull()?.let(::selectModel)
    }

    private fun updateConfig(newConfig: ServerConfig) {
        config = newConfig
        settings.save(newConfig)
    }

    private fun emptyConversation() = Conversation(UUID.randomUUID().toString(), "", emptyList())

    private fun describe(throwable: Throwable) = throwable.message ?: throwable.javaClass.simpleName
}
