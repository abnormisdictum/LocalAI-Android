package app.localchat.chat

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.localchat.Session
import app.localchat.projects.Projects
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** How often the list is read again while a chat is working and the app is on screen, so the side panel sees replies finish. LocalAI has no events for it. */
private const val POLL_MS = 3_000L

/**
 * The side panel's chats: the list as the server has it, which ones have a reply the person has not
 * seen yet, and naming chats after what they are about. [onScreen] is the id of the open chat.
 * Reads of the list run one at a time, so each one starts from the one before.
 */
class ChatList(private val session: Session, private val scope: CoroutineScope, private val onScreen: () -> String?) {
    var chats by mutableStateOf(emptyList<Chat>()); private set

    /** Chats whose reply finished while the person was elsewhere: a blue dot until they open them. */
    var unread by mutableStateOf(emptySet<String>()); private set

    /** Whether the server answered when it was last asked for the list. */
    var reached by mutableStateOf(true); private set

    private val reading = Mutex()
    private var poll: Job? = null
    private var watched = false

    /** Chats already given a model-written title (tried once each). */
    private val named = mutableSetOf<String>()

    /** Reads the list. A chat that stopped working while not on screen becomes unread; while any works, it is read again soon. */
    suspend fun load(): Unit = reading.withLock {
        val fresh = try {
            Chats.list(session.http)
        } catch (failure: IOException) {
            reached = false
            throw failure
        }
        reached = true
        val running = fresh.filter { it.running }.map { it.id }.toSet()
        chats.filter { it.running && it.id !in running && it.id != onScreen() }.forEach { finishedElsewhere(it.id) }
        chats = fresh
        if (watched) watch()
    }

    /** The app is on screen: the list keeps up with the chats that work, until [rest]. */
    fun follow() {
        watched = true
        watch()
    }

    fun rest() {
        watched = false
        poll?.cancel()
    }

    private fun watch() {
        if (poll?.isActive != true && chats.any(Chat::running)) poll = scope.launch {
            while (chats.any(Chat::running)) {
                delay(POLL_MS)
                try {
                    load()
                } catch (_: IOException) {
                    // a missed read is made up by the next one
                }
            }
        }
    }

    /** Forgets this server's chats, for another server. */
    fun reset() {
        poll?.cancel()
        chats = emptyList()
        unread = emptySet()
        named.clear()
    }

    fun seen(id: String) {
        unread = unread - id
    }

    fun finishedElsewhere(id: String) {
        unread = unread + id
    }

    /** Chat [old] was saved again as [next]: its marks move with it. */
    fun replaced(old: String, next: String) {
        if (old in unread) unread = unread - old + next
        if (named.remove(old)) named += next
    }

    suspend fun rename(chat: Chat, title: String) {
        Chats.rename(session.http, chat.id, title)
        load()
    }

    suspend fun delete(chat: Chat) {
        Chats.delete(session.http, chat.id)
        load()
    }

    /** Moves [chat] to a project, or out of any with "". */
    suspend fun move(chat: Chat, projectId: String) {
        Projects.move(session.http, chat.id, projectId)
        load()
    }

    /** A copy of the whole chat, as a new chat. */
    suspend fun duplicate(chat: Chat): Chat = Chats.fork(session.http, chat.id, null).also { load() }

    /** A title for [chat] written by its model, for the rename dialog. */
    suspend fun suggestTitle(chat: Chat) = Titles.suggest(session.http, modelOf(chat), Chats.lines(session.http, chat.id))

    /** Once the first reply is in, names the chat after what it is about, unless the person named it. Returns the new title. */
    suspend fun nameIfNeeded(id: String, lines: List<Line>): String? {
        val chat = chats.firstOrNull { it.id == id } ?: return null
        if (lines.none { it.role == "assistant" } || !named.add(id)) return null // tried once, after the first reply
        return Titles.name(session.http, id, chat.title, modelOf(chat), lines)?.also { load() }
    }

    fun modelOf(chat: Chat) = chat.model.ifBlank { session.config.model }
}
