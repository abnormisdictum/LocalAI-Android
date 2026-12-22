package app.localchat.talk

import app.localchat.chat.Chat
import app.localchat.chat.ChatSettings
import app.localchat.chat.Chats
import app.localchat.core.Http
import app.localchat.core.ServerError
import app.localchat.projects.Projects
import app.localchat.projects.ToolLists
import java.time.Duration
import java.time.Instant
import java.time.OffsetDateTime

/**
 * Talk threads: the Talk assistant's chats on its own server, all in the "Voice" project (made the
 * first time), never mixed with the app's chats. Each agent, and the models together, have their own
 * thread, which a new talk carries on in while its last message is recent.
 */
class TalkThreads(private val store: TalkStore, private val settings: TalkSettings) {
    private val connection: Http = settings.http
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

    /**
     * The id of the person's Voice project on Talk's server. It is followed by the id Talk saved, so a
     * rename doesn't lose it; when [create], an archived one is restored and a deleted one made again.
     * Without a saved id (the first talk, or after a delete) an active project named Voice is taken.
     */
    private suspend fun project(create: Boolean): String? {
        val saved = store.project(server)?.let { id -> runCatching { Projects.get(connection, id) }.getOrElse { if (it is ServerError && it.code == 404) null else throw it } }
        if (saved != null) {
            if (create && saved.archived) Projects.restore(connection, saved.id)
            return saved.id
        }
        val id = Projects.list(connection).firstOrNull { it.name == PROJECT && it.active }?.id
            ?: if (create) Projects.create(connection, PROJECT, "Talks with the Talk assistant", ToolLists(), ToolLists()).id else null
        id?.let { store.saveProject(server, it) }
        return id
    }

    companion object {
        const val PROJECT = "Voice"
    }
}
