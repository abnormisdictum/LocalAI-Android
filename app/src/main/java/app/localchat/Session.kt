package app.localchat

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

import androidx.compose.runtime.mutableStateOf
import app.localchat.core.Http

/**
 * The connection and what it brings: where the server is, what the signed-in user may do there, how
 * it is branded and which models it has, plus this phone's own choices (developer mode, thinking tags).
 */
class Session(private val settings: Settings) {
    var config by mutableStateOf(settings.load()); private set
    var devMode by mutableStateOf(settings.loadDevMode()); private set
    var thinkTags by mutableStateOf(settings.loadThinkTags()); private set
    var access by mutableStateOf(Access.FULL); private set

    /** The server's name, logo and colours; LocalAI's own until the server says otherwise. */
    var branding by mutableStateOf(Branding()); private set
    var models by mutableStateOf(emptyList<String>()); private set

    /** The way to the server. */
    val http get() = Http(config)

    val connected get() = config.baseUrl.isNotBlank()

    /** Reads access, branding and models from the server, and makes sure a model the server has is chosen. */
    suspend fun load() {
        branding = runCatching { Brandings.load(config) }.getOrDefault(Branding()) // never worth an error
        access = Access.load(config)
        models = Models.installed(config)
        if (config.model !in models) models.firstOrNull()?.let(::selectModel)
    }

    fun connect(baseUrl: String, apiKey: String, headers: String) = save(config.copy(baseUrl = baseUrl.trim(), apiKey = apiKey.trim(), headers = headers.trim()))

    fun selectModel(model: String) = save(config.copy(model = model))

    fun saveThinkTags(open: String, close: String) {
        thinkTags = ThinkTags(open.trim(), close.trim())
        settings.saveThinkTags(thinkTags)
    }

    fun saveDevMode(on: Boolean) {
        devMode = on
        settings.saveDevMode(on)
    }

    /** The chat that was open when the app was last used, on this server; null when it was a new chat. */
    val lastChat get() = settings.loadLastChat()

    /** Remembers the open chat ([id] null: a new chat), so the next start opens it again. */
    fun rememberChat(id: String?) = settings.saveLastChat(id)

    private fun save(next: ServerConfig) {
        config = next
        settings.save(next)
    }
}
