package app.localchat.talk

import app.localchat.agents.Agents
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
 * first time), never mixed with the app's chats. Only the threads of an agent with a project or folders
 * of its own can't be there: those are known by their ids, kept on this phone. Each agent, and the models together, have their own
 * thread, which a new talk carries on in while its last message is recent.
 */
class TalkThreads(private val store: TalkStore, private val settings: TalkSettings) {
    private val connection: Http = settings.http
    private val server = TalkStore.server(settings)

    /** Every talk thread, newest first; none before the first talk. */
    suspend fun list(): List<Chat> = (project(create = false)?.let { Chats.inProject(connection, it) }.orEmpty() + apart()).distinctBy { it.id }.sortedByDescending(::changed)

    /** The threads outside the Voice project; one deleted on the server is forgotten. */
    private suspend fun apart(): List<Chat> {
        val ids = store.apart(server)
        val chats = ids.mapNotNull { id -> orNull { Chats.get(connection, id) } }
        if (chats.size < ids.size) store.saveApart(server, chats.map { it.id })
        return chats
    }

    /** When [chat] last changed; long ago when the server doesn't say. */
    private fun changed(chat: Chat): Instant = runCatching { OffsetDateTime.parse(chat.updated).toInstant() }.getOrDefault(Instant.EPOCH)

    /** What [call] reads; null when the server no longer has it. */
    private suspend fun <T> orNull(call: suspend () -> T): T? = runCatching { call() }.getOrElse { if (it is ServerError && it.code == 404) null else throw it }

    /** The last thread with [target] when its last message is recent enough to carry on in, and its agent didn't move to another project since; null starts a new one. */
    suspend fun recent(target: Target): Chat? {
        val id = store.lastThread(server, key(target))?.takeIf { settings.continueMinutes > 0 } ?: return null
        val chat = runCatching { Chats.get(connection, id) }.getOrNull() ?: return null
        return chat.takeIf { Duration.between(changed(it), Instant.now()) < Duration.ofMinutes(settings.continueMinutes.toLong()) && (!target.isAgent || takes(it, target.agentId)) }
    }

    /** Whether [chat] is where the agent is now: the server takes nothing new in the chats an agent left behind in another project. */
    private suspend fun takes(chat: Chat, agentId: String): Boolean {
        val home = runCatching { Agents.get(connection, agentId).projectId }.getOrNull() ?: return false
        return if (home.isEmpty()) chat.projectId.isEmpty() || chat.projectId == store.project(server) else chat.projectId == home
    }

    /**
     * A new thread with [target] ([model] when it is a model), in the Voice project (a server without
     * projects still gets a plain chat) unless its agent can't be there, set to Talk's prompt once, when it starts.
     */
    suspend fun create(target: Target, model: String): Chat {
        val apart = target.isAgent && Agents.get(connection, target.agentId).let { it.fenced || it.projectId.isNotEmpty() }
        val project = if (apart) null else runCatching { project(create = true) }.getOrNull()
        val chat = Chats.create(connection, agentId = target.agentId.ifEmpty { null }, model = model, projectId = project)
        if (apart) store.saveApart(server, store.apart(server) + chat.id)
        settings.prompt.takeIf { it != ChatSettings() }?.let { prompt -> val _ = runCatching { Chats.saveSettings(connection, chat.id, prompt) } }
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
        val saved = store.project(server)?.let { id -> orNull { Projects.get(connection, id) } }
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
