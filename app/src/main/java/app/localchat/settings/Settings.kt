package app.localchat.settings

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import app.localchat.chat.ThinkTags
import app.localchat.core.ServerConfig

/** Persists the server address, optional API key, proxy headers, chosen model and last open chat in app-private storage. */
class Settings(private val prefs: SharedPreferences) {
    constructor(context: Context) : this(context.getSharedPreferences("settings", Context.MODE_PRIVATE))

    fun load() = ServerConfig(
        baseUrl = prefs.getString(KEY_URL, "").orEmpty(),
        apiKey = prefs.getString(KEY_API_KEY, "").orEmpty(),
        model = prefs.getString(KEY_MODEL, "").orEmpty(),
        headers = prefs.getString(KEY_HEADERS, "").orEmpty(),
    )

    fun save(config: ServerConfig) = prefs.edit {
        putString(KEY_URL, config.baseUrl)
        putString(KEY_API_KEY, config.apiKey)
        putString(KEY_MODEL, config.model)
        putString(KEY_HEADERS, config.headers)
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

    /** The id of the chat that was open last, reopened when the app starts; null after a new chat. */
    fun loadLastChat(): String? = prefs.getString(KEY_LAST_CHAT, null)

    fun saveLastChat(id: String?) = prefs.edit { putString(KEY_LAST_CHAT, id) }

    private companion object {
        const val KEY_URL = "base_url"
        const val KEY_API_KEY = "api_key"
        const val KEY_MODEL = "model"
        const val KEY_HEADERS = "headers"
        const val KEY_THINK_OPEN = "think_open"
        const val KEY_THINK_CLOSE = "think_close"
        const val KEY_DEV_MODE = "developer_mode"
        const val KEY_GUESS = "guess_people"
        const val KEY_LAST_CHAT = "last_chat"
    }
}
