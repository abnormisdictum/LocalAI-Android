package app.localchat

import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.localchat.browser.SearchEngine
import app.localchat.chat.ThinkTags
import app.localchat.core.Access
import app.localchat.core.Branding
import app.localchat.core.Http
import app.localchat.core.ServerConfig
import app.localchat.core.access
import app.localchat.core.branding
import app.localchat.core.models
import app.localchat.settings.OtherServer
import app.localchat.settings.Settings
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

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
    val http by derivedStateOf { Http(config) }

    val connected get() = config.baseUrl.isNotBlank()

    /** Reads access, branding and models from the server at the same time, and makes sure a model the server has is chosen. */
    suspend fun load() {
        coroutineScope {
            val http = http
            val looks = async { http.branding() }
            val rights = async { http.access() }
            val installed = async { http.models() }
            branding = looks.await() ?: Branding()
            access = rights.await()
            models = installed.await()
        }
        if (config.model !in models) models.firstOrNull()?.let(::selectModel)
    }

    /** The servers that aren't in use now. */
    var others by mutableStateOf(settings.loadOthers()); private set

    /** Uses [next] from now on. The one in use until now is kept for switching back, unless [next] is that one [edited]. */
    fun connect(next: ServerConfig, edited: Boolean) {
        val before = config
        keep((if (edited || !connected) others else listOf(OtherServer(before, System.currentTimeMillis())) + others).filter { it.config.place != next.place })
        save(next)
    }

    fun forget(server: OtherServer) = keep(others - server)

    private fun keep(servers: List<OtherServer>) {
        others = servers
        settings.saveOthers(servers)
    }

    fun selectModel(model: String) = save(config.copy(model = model))

    fun saveThinkTags(open: String, close: String) {
        thinkTags = ThinkTags(open.trim(), close.trim())
        settings.saveThinkTags(thinkTags)
    }

    fun saveDevMode(on: Boolean) {
        devMode = on
        settings.saveDevMode(on)
    }

    /** Whether the server may guess the age, gender and mood of people in pictures and recordings; off until the person turns it on. */
    var guess by mutableStateOf(settings.loadGuess()); private set

    fun saveGuess(on: Boolean) {
        guess = on
        settings.saveGuess(on)
    }

    /** Whether the model thinks less while it uses the browser, in chats that don't set how much it thinks. */
    var quickSteps by mutableStateOf(settings.loadQuickSteps()); private set

    fun saveQuickSteps(on: Boolean) {
        quickSteps = on
        settings.saveQuickSteps(on)
    }

    /** Where the in-chat browser searches the web. */
    var search by mutableStateOf(settings.loadSearch()); private set

    fun saveSearch(with: SearchEngine) {
        search = with
        settings.saveSearch(with)
    }

    /** Whether chats that run on this phone go on while the app is away, under a notification. */
    var background by mutableStateOf(settings.loadBackground()); private set

    fun saveBackground(on: Boolean) {
        background = on
        settings.saveBackground(on)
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
