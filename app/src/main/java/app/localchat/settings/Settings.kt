package app.localchat.settings

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import app.localchat.browser.SearchEngine
import app.localchat.chat.ThinkTags
import app.localchat.core.ServerConfig
import app.localchat.core.objects
import app.localchat.core.text
import org.json.JSONArray
import org.json.JSONObject

/** A server the person also uses, and when they last did. */
data class OtherServer(val config: ServerConfig, val used: Long)

/** Persists the server address, optional API key, proxy headers, chosen model and last open chat in app-private storage. */
class Settings(private val prefs: SharedPreferences) {
    constructor(context: Context) : this(context.getSharedPreferences("settings", Context.MODE_PRIVATE))

    fun load() = ServerConfig(
        baseUrl = prefs.getString(KEY_URL, "").orEmpty(),
        apiKey = prefs.getString(KEY_API_KEY, "").orEmpty(),
        model = prefs.getString(KEY_MODEL, "").orEmpty(),
        headers = prefs.getString(KEY_HEADERS, "").orEmpty(),
        away = prefs.getString(KEY_AWAY, "").orEmpty(),
        name = prefs.getString(KEY_NAME, "").orEmpty(),
    )

    fun save(config: ServerConfig) = prefs.edit {
        putString(KEY_URL, config.baseUrl)
        putString(KEY_API_KEY, config.apiKey)
        putString(KEY_MODEL, config.model)
        putString(KEY_HEADERS, config.headers)
        putString(KEY_AWAY, config.away)
        putString(KEY_NAME, config.name)
    }

    /** The servers that aren't in use now, the last used first. */
    fun loadOthers(): List<OtherServer> = JSONArray(prefs.getString(KEY_OTHERS, "[]")).objects().map {
        OtherServer(ServerConfig(it.text("url"), it.text("key"), it.text("model"), it.text("headers"), it.text("away"), it.text("name")), it.optLong("used"))
    }

    fun saveOthers(servers: List<OtherServer>) = prefs.edit {
        putString(KEY_OTHERS, JSONArray(servers.map { (config, used) ->
            JSONObject().put("url", config.baseUrl).put("key", config.apiKey).put("model", config.model).put("headers", config.headers).put("away", config.away).put("name", config.name).put("used", used)
        }).toString())
    }

    /** Thinking tags for showing replies; they stay on this phone and are never sent to the server. */
    fun loadThinkTags() = ThinkTags(prefs.getString(KEY_THINK_OPEN, "").orEmpty(), prefs.getString(KEY_THINK_CLOSE, "").orEmpty())

    fun saveThinkTags(tags: ThinkTags) = prefs.edit {
        putString(KEY_THINK_OPEN, tags.open)
        putString(KEY_THINK_CLOSE, tags.close)
    }

    /** Developer mode shows technical settings and error details; it is a choice of this phone only. */
    fun loadDevMode() = prefs.getBoolean(KEY_DEV_MODE, false)

    fun saveDevMode(on: Boolean) = prefs.edit { putBoolean(KEY_DEV_MODE, on) }

    /** Guesses about people in pictures and recordings are off until the person turns them on. */
    fun loadGuess() = prefs.getBoolean(KEY_GUESS, false)

    fun saveGuess(on: Boolean) = prefs.edit { putBoolean(KEY_GUESS, on) }

    fun loadSearch() = SearchEngine.named(prefs.getString(KEY_SEARCH, null))

    fun saveSearch(with: SearchEngine) = prefs.edit { putString(KEY_SEARCH, with.name) }

    /** Chats that run on this phone go on while the app is away, unless the person turns that off. */
    fun loadBackground() = prefs.getBoolean(KEY_BACKGROUND, true)

    fun saveBackground(on: Boolean) = prefs.edit { putBoolean(KEY_BACKGROUND, on) }

    /** The model thinks less while it uses the browser, unless the person turns that off. */
    fun loadQuickSteps() = prefs.getBoolean(KEY_QUICK_STEPS, true)

    fun saveQuickSteps(on: Boolean) = prefs.edit { putBoolean(KEY_QUICK_STEPS, on) }

    /** The id of the chat that was open last, reopened when the app starts; null after a new chat. */
    fun loadLastChat(): String? = prefs.getString(KEY_LAST_CHAT, null)

    fun saveLastChat(id: String?) = prefs.edit { putString(KEY_LAST_CHAT, id) }

    private companion object {
        const val KEY_URL = "base_url"
        const val KEY_API_KEY = "api_key"
        const val KEY_MODEL = "model"
        const val KEY_HEADERS = "headers"
        const val KEY_AWAY = "away_url"
        const val KEY_NAME = "server_name"
        const val KEY_OTHERS = "other_servers"
        const val KEY_THINK_OPEN = "think_open"
        const val KEY_THINK_CLOSE = "think_close"
        const val KEY_DEV_MODE = "developer_mode"
        const val KEY_GUESS = "guess_people"
        const val KEY_SEARCH = "browser_search"
        const val KEY_BACKGROUND = "local_background"
        const val KEY_QUICK_STEPS = "browser_quick_steps"
        const val KEY_LAST_CHAT = "last_chat"
    }
}
