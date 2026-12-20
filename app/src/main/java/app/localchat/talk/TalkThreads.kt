package app.localchat.talk

import app.localchat.Api
import app.localchat.Chat
import app.localchat.ChatSettings
import app.localchat.Chats
import app.localchat.Json
import app.localchat.ServerConfig
import org.json.JSONObject
import java.time.Duration
import java.time.Instant
import java.time.OffsetDateTime

/**
 * Talk threads: the Talk assistant's chats on its own server, all in the "Voice" project (made the
 * first time), never mixed with the app's chats. Each agent, and the models together, have their own
 * thread, which a new talk carries on in while its last message is recent.
 */
class TalkThreads(private val store: TalkStore, private val settings: TalkSettings) {
    private val connection: ServerConfig = settings.connection
    private val server = TalkStore.server(settings)

    /** Every talk thread, newest first; none before the first talk. */
    suspend fun list(): List<Chat> = project(create = false)?.let { Chats.inProject(connection, it) }.orEmpty()

    /** The last thread with [target] when its last message is recent enough to carry on in; null starts a new one. */
    suspend fun recent(target: Target): Chat? {
        val id = store.lastThread(server, key(target))?.takeIf { settings.continueMinutes > 0 } ?: return null
        val chat = runCatching { Chats.get(connection, id) }.getOrNull() ?: return null
        val last = runCatching { OffsetDateTime.parse(chat.updated).toInstant() }.getOrNull() ?: return null
        return chat.takeIf { Duration.between(last, Instant.now()) < Duration.ofMinutes(settings.continueMinutes.toLong()) }
    }

    /**
     * A new thread with [target] ([model] when it is a model), in the Voice project (a server without
     * projects still gets a plain chat), set to Talk's prompt once, when it starts.
     */
    suspend fun create(target: Target, model: String): Chat {
        val project = runCatching { project(create = true) }.getOrNull()
        val chat = Chats.create(connection, agentId = target.agentId.ifEmpty { null }, model = model, projectId = project)
        settings.prompt.takeIf { it != ChatSettings() }?.let { prompt -> runCatching { Chats.saveSettings(connection, chat.id, prompt) } }
        return chat
    }

    fun remember(target: Target, chat: Chat) = store.saveLastThread(server, key(target), chat.id)

    /** Threads are kept per agent; all models share one, switched to the model that answers. */
    private fun key(target: Target) = if (target.isAgent) "agent:${target.agentId}" else "model"

    /** The id of the person's Voice project, found (and when [create], made) on Talk's server. */
    private suspend fun project(create: Boolean): String? {
        val projects = Json.objects(JSONObject(Api.get(connection, "/api/chats/projects")).optJSONArray("projects"))
        val id = projects.firstOrNull { it.optString("name") == PROJECT && it.optString("status", "active") == "active" }?.getString("id")
            ?: if (create) JSONObject(Api.post(connection, "/api/chats/projects", JSONObject().put("name", PROJECT).put("description", "Talks with the Talk assistant").toString())).getString("id") else null
        id?.let { store.saveProject(server, it) }
        return id
    }

    companion object {
        const val PROJECT = "Voice"
    }
}
