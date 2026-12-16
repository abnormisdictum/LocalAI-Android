package app.localchat

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import app.localchat.voice.VoiceSettings
import org.json.JSONObject

/** Persists the server address, optional API key, proxy headers and chosen model in app-private storage. */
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

    /** Talk mode's choices; they stay as set whether or not Developer mode is on. */
    fun loadVoice() = VoiceSettings.fromJson(prefs.getString(KEY_VOICE, "").orEmpty())

    fun saveVoice(voice: VoiceSettings) = prefs.edit { putString(KEY_VOICE, voice.toJson()) }

    /**
     * Calls [changed] whenever talk mode's choices are saved, also from the talk window or the
     * notification, so no screen keeps an old copy. Android holds the returned listener weakly: keep it.
     */
    fun onVoiceSaved(changed: () -> Unit) =
        SharedPreferences.OnSharedPreferenceChangeListener { _, key -> if (key == KEY_VOICE) changed() }.also(prefs::registerOnSharedPreferenceChangeListener)

    /**
     * The chat the last voice talk with [who] (a model, or a saved agent's id) was saved in on the
     * server set now, so the next one can carry on there.
     */
    fun loadTalkChat(who: String): String? = talkChats().optString(talkKey(who)).ifEmpty { null }

    fun saveTalkChat(who: String, id: String) = prefs.edit { putString(KEY_TALK_CHAT, talkChats().put(talkKey(who), id).toString()) }

    /** Chat [old] was saved again as [next]: a talk that would carry on in it carries on in [next]. */
    fun replaceTalkChat(old: String, next: String) {
        val chats = talkChats()
        chats.keys().asSequence().toList().filter { chats.optString(it) == old }.forEach { chats.put(it, next) }
        prefs.edit { putString(KEY_TALK_CHAT, chats.toString()) }
    }

    private fun talkKey(who: String) = prefs.getString(KEY_URL, "").orEmpty().trimEnd('/') + " " + who

    private fun talkChats() = runCatching { JSONObject(prefs.getString(KEY_TALK_CHAT, "{}").orEmpty()) }.getOrElse { JSONObject() }

    private companion object {
        const val KEY_URL = "base_url"
        const val KEY_API_KEY = "api_key"
        const val KEY_MODEL = "model"
        const val KEY_HEADERS = "headers"
        const val KEY_THINK_OPEN = "think_open"
        const val KEY_THINK_CLOSE = "think_close"
        const val KEY_DEV_MODE = "developer_mode"
        const val KEY_VOICE = "voice"
        const val KEY_TALK_CHAT = "talk_chat"
    }
}
