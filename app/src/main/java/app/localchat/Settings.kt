package app.localchat

import android.content.Context
import androidx.core.content.edit

/** Persists the server address, optional API key, proxy headers and chosen model in app-private storage. */
class Settings(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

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

    private companion object {
        const val KEY_URL = "base_url"
        const val KEY_API_KEY = "api_key"
        const val KEY_MODEL = "model"
        const val KEY_HEADERS = "headers"
        const val KEY_THINK_OPEN = "think_open"
        const val KEY_THINK_CLOSE = "think_close"
    }
}
