package app.localchat.talk

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import app.localchat.core.Route
import app.localchat.core.ServerConfig
import app.localchat.core.text
import app.localchat.core.texts
import app.localchat.settings.Settings
import org.json.JSONArray
import org.json.JSONObject

/**
 * The Talk assistant's own storage on this phone, a file apart from the app's settings: its
 * [TalkSettings], the thread each target last talked in, the Voice project's id, whether the
 * side panel's Talk threads list is open, and until when listening for the wake phrase is paused. Thread, project and automation ids are kept per server.
 */
class TalkStore(private val prefs: SharedPreferences) {
    fun load() = TalkSettings.fromJson(prefs.getString(KEY_SETTINGS, "").orEmpty())

    fun save(settings: TalkSettings) = prefs.edit { putString(KEY_SETTINGS, settings.toJson()) }

    /** Saves what [change] makes of the settings as they are now, so two quick changes never undo each other; returns what was saved. */
    fun update(change: (TalkSettings) -> TalkSettings): TalkSettings = change(load()).also(::save)

    /** The thread the last talk with [who] (an agent, or the models) was in, on [server]. */
    fun lastThread(server: String, who: String): String? = map(KEY_THREADS).optString("$server $who").ifEmpty { null }

    fun saveLastThread(server: String, who: String, id: String) = put(KEY_THREADS, "$server $who", id)

    /** The id of the Voice project on [server], once found or made. */
    fun project(server: String): String? = map(KEY_PROJECTS).text(server).ifEmpty { null }

    fun saveProject(server: String, id: String) = put(KEY_PROJECTS, server, id)

    /** The threads on [server] that can't be in the Voice project, because their agent has a project or folders of its own. */
    fun apart(server: String): List<String> = map(KEY_APART).texts(server)

    fun saveApart(server: String, ids: List<String>) = prefs.edit { putString(KEY_APART, map(KEY_APART).put(server, JSONArray(ids)).toString()) }

    /** The automations on [server] that may start a talk on this phone, by their ids. Only the person adds one: the server knows nothing of it. */
    fun callers(server: String): List<String> = map(KEY_CALLERS).texts(server)

    fun saveCaller(server: String, id: String, may: Boolean) =
        prefs.edit { putString(KEY_CALLERS, map(KEY_CALLERS).put(server, JSONArray(callers(server) - id + listOfNotNull(id.takeIf { may }))).toString()) }

    /** When listening for the wake phrase starts again after a pause, in the phone's clock time; 0 when it isn't paused. Never more than [PAUSE_MS] away, also when the clock was set back. */
    var pausedUntil: Long
        get() = prefs.getLong(KEY_PAUSED, 0).takeIf { it - System.currentTimeMillis() in 1..PAUSE_MS } ?: 0
        set(time) = prefs.edit { putLong(KEY_PAUSED, time) }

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
        private const val KEY_APART = "apart"
        private const val KEY_CALLERS = "callers"
        private const val KEY_THREADS_OPEN = "threads_open"
        private const val KEY_PAUSED = "paused_until"

        /** How long "Pause for an hour" lasts. */
        const val PAUSE_MS = 3_600_000L

        /** Talk's store; the first time, filled with a copy of the app's connection. */
        fun of(context: Context): TalkStore = TalkStore(context.getSharedPreferences("talk", Context.MODE_PRIVATE)).apply {
            Route.watch(context)
            seed(Settings(context).load().let { TalkSettings(serverUrl = it.baseUrl, apiKey = it.apiKey, headers = it.headers, awayUrl = it.away) })
        }

        /** The server a store key is kept under: its address without a trailing slash. */
        fun server(settings: TalkSettings) = server(settings.connection)

        fun server(connection: ServerConfig) = connection.baseUrl.trimEnd('/')
    }
}
