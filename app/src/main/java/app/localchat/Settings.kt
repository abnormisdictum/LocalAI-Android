package app.localchat

import android.content.Context
import androidx.core.content.edit

/** Persists the server address, optional API key and chosen model in app-private storage. */
class Settings(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    fun load() = ServerConfig(
        baseUrl = prefs.getString(KEY_URL, "").orEmpty(),
        apiKey = prefs.getString(KEY_API_KEY, "").orEmpty(),
        model = prefs.getString(KEY_MODEL, "").orEmpty(),
    )

    fun save(config: ServerConfig) = prefs.edit {
        putString(KEY_URL, config.baseUrl)
        putString(KEY_API_KEY, config.apiKey)
        putString(KEY_MODEL, config.model)
    }

    private companion object {
        const val KEY_URL = "base_url"
        const val KEY_API_KEY = "api_key"
        const val KEY_MODEL = "model"
    }
}
