package app.localchat.chat

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.localchat.Session
import app.localchat.core.Http
import app.localchat.core.ServerError
import app.localchat.core.objects
import app.localchat.core.optional
import app.localchat.core.text
import app.localchat.core.tr
import org.json.JSONArray
import org.json.JSONObject

/** One of the settings files LocalAI keeps in the person's folder: what it holds, and the version a change is based on. */
data class HomeFile(val data: JSONObject, val version: Long)

/** Those files (/api/chats/wellknown/{name}), which the person's web page shares. */
object HomeFiles {
    private const val CONFLICT = 409

    suspend fun read(http: Http, name: String) = http.get(path(name)).let {
        HomeFile(it.optJSONObject("data") ?: JSONObject(), it.optLong("version"))
    }

    /** Applies [change] to the newest file; when it changed on the way, once more on top of that. */
    suspend fun change(http: Http, name: String, change: (JSONObject) -> Unit): JSONObject = try {
        write(http, name, change)
    } catch (refused: ServerError) {
        if (refused.code != CONFLICT) throw refused
        write(http, name, change)
    }

    private suspend fun write(http: Http, name: String, change: (JSONObject) -> Unit): JSONObject {
        val file = read(http, name)
        change(file.data)
        http.put(path(name), JSONObject().put("values", file.data), version = file.version)
        return file.data
    }

    private fun path(name: String) = Http.path("/api/chats/wellknown", name)
}

/** A saved way to start a chat: its [model], thinking [effort] and [switches] ("" and untouched mean the usual ones). */
data class Setup(val id: String, val name: String, val model: String = "", val effort: String = "", val switches: Switches = Switches()) {
    companion object {
        /** No setup: the usual model and tools. */
        val NONE = Setup("", "")
    }
}

/** The person's setups (LocalAI/setups.json), shared with LocalAI's web page, and the [default] new chats start with. */
class SetupList(private val session: Session) {
    var all by mutableStateOf(emptyList<Setup>()); private set
    var defaultId by mutableStateOf(""); private set

    /** Whether the server keeps setups for this person at all. */
    var available by mutableStateOf(false); private set

    val default get() = all.firstOrNull { it.id == defaultId }

    suspend fun load() {
        val file = optional(null) { HomeFiles.read(session.http, FILE) }
        available = file != null
        show(file?.data ?: JSONObject())
    }

    fun reset() {
        available = false
        show(JSONObject())
    }

    /** Saves [setup] under a free id and name, and returns it as saved. */
    suspend fun add(setup: Setup): Setup {
        var saved = setup
        change { data ->
            val list = data.setups()
            check(list.size < MAX) { tr("You already have {} setups. Delete one first.", MAX) }
            saved = setup.copy(
                id = free(setup.name.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').take(MAX_ID).trim('-').ifEmpty { "setup" }, "-", list.map { it.text("id") }),
                name = free(setup.name.trim().take(MAX_NAME), " ", list.map { it.text("name") }),
            )
            data.put("setups", JSONArray(list + json(saved)))
        }
        return saved
    }

    suspend fun rename(setup: Setup, name: String) = change { data -> data.setups().firstOrNull { it.text("id") == setup.id }?.put("name", name.trim().take(MAX_NAME)) }

    suspend fun delete(setup: Setup) = change { data ->
        data.put("setups", JSONArray(data.setups().filter { it.text("id") != setup.id }))
        if (data.text("default") == setup.id) data.put("default", "")
    }

    /** New chats start with [setup] from now on; null: with none. */
    suspend fun makeDefault(setup: Setup?) = change { it.put("default", setup?.id.orEmpty()) }

    private suspend fun change(change: (JSONObject) -> Unit) = show(HomeFiles.change(session.http, FILE) { data -> change(data); if (!data.has("setups")) data.put("setups", JSONArray()) })

    private fun show(data: JSONObject) {
        all = data.setups().map(::setup).filter { it.id.isNotEmpty() && it.name.isNotEmpty() }
        defaultId = data.text("default")
    }

    private fun JSONObject.setups() = objects("setups")

    private fun setup(json: JSONObject) = Setup(json.text("id"), json.text("name"), json.text("model"), json.text("effort"), Switches.of(json.optJSONObject("tools")))

    private fun json(setup: Setup) = JSONObject().put("id", setup.id).put("name", setup.name).put("model", setup.model).put("effort", setup.effort).put("tools", setup.switches.json())

    /** [name], or with the first number after it that isn't [taken] yet. */
    private fun free(name: String, join: String, taken: List<String>): String =
        (sequenceOf(name) + generateSequence(2) { it + 1 }.map { "$name$join$it" }).first { option -> taken.none { it.equals(option, ignoreCase = true) } }

    private companion object {
        const val FILE = "setups"
        const val MAX = 50
        const val MAX_NAME = 56 // the server takes 60, and a number may follow
        const val MAX_ID = 36 // of 40, likewise
    }
}
