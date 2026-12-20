package app.localchat.talk

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import app.localchat.Settings
import org.json.JSONObject

/**
 * The Talk assistant's own storage on this phone, a file apart from the app's settings: its
 * [TalkSettings], the thread each target last talked in, the Voice project's id, and whether the
 * side panel's Talk threads list is open. Thread and project ids are kept per server.
 */
class TalkStore(private val prefs: SharedPreferences) {
    fun load() = TalkSettings.fromJson(prefs.getString(KEY_SETTINGS, "").orEmpty())

    fun save(settings: TalkSettings) = prefs.edit { putString(KEY_SETTINGS, settings.toJson()) }

    /** Saves what [change] makes of the settings as they are now, so two quick changes never undo each other. */
    fun update(change: (TalkSettings) -> TalkSettings) = save(change(load()))

    /**
     * Calls [changed] whenever the settings are saved, from any screen, the talk window or the
     * notification, so nothing keeps an old copy. Android holds the returned listener weakly: keep it.
     */
    fun onSaved(changed: () -> Unit) =
        SharedPreferences.OnSharedPreferenceChangeListener { _, key -> if (key == KEY_SETTINGS) changed() }.also(prefs::registerOnSharedPreferenceChangeListener)

    /** The thread the last talk with [who] (an agent, or the models) was in, on [server]. */
    fun lastThread(server: String, who: String): String? = map(KEY_THREADS).optString("$server $who").ifEmpty { null }

    fun saveLastThread(server: String, who: String, id: String) = put(KEY_THREADS, "$server $who", id)

    /** The id of the Voice project on [server], once found or made. */
    fun project(server: String): String? = map(KEY_PROJECTS).optString(server).ifEmpty { null }

    fun saveProject(server: String, id: String) = put(KEY_PROJECTS, server, id)

    var threadsOpen: Boolean
        get() = prefs.getBoolean(KEY_THREADS_OPEN, true)
        set(open) = prefs.edit { putBoolean(KEY_THREADS_OPEN, open) }

    /** Before Talk was ever set: its connection starts as a copy of [app]'s, and from then on the two never follow each other. */
    fun seed(app: TalkSettings) {
        if (!prefs.contains(KEY_SETTINGS)) save(app)
    }

    private fun map(key: String) = runCatching { JSONObject(prefs.getString(key, "{}").orEmpty()) }.getOrElse { JSONObject() }

    private fun put(key: String, name: String, value: String) = prefs.edit { putString(key, map(key).put(name, value).toString()) }

    companion object {
        private const val KEY_SETTINGS = "settings"
        private const val KEY_THREADS = "threads"
        private const val KEY_PROJECTS = "projects"
        private const val KEY_THREADS_OPEN = "threads_open"

        /** Talk's store; the first time, filled with a copy of the app's connection. */
        fun of(context: Context): TalkStore = TalkStore(context.getSharedPreferences("talk", Context.MODE_PRIVATE)).apply {
            seed(Settings(context).load().let { TalkSettings(serverUrl = it.baseUrl, apiKey = it.apiKey, headers = it.headers) })
        }

        /** The server a store key is kept under: its address without a trailing slash. */
        fun server(settings: TalkSettings) = settings.connection.baseUrl.trimEnd('/')
    }
}
