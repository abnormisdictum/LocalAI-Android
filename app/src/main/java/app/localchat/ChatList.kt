package app.localchat

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

import androidx.compose.runtime.mutableStateOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** How often the list is read again while a chat is working, so the side panel sees replies finish. */
private const val POLL_MS = 3_000L

/**
 * The side panel's chats: the list as the server has it, which ones have a reply the person has not
 * seen yet, and naming chats after what they are about. [onScreen] is the id of the open chat.
 */
class ChatList(private val session: Session, private val scope: CoroutineScope, private val onScreen: () -> String?) {
    var chats by mutableStateOf(emptyList<Chat>()); private set

    /** Chats whose reply finished while the person was elsewhere: a green dot until they open them. */
    var unread by mutableStateOf(emptySet<String>()); private set

    private var poll: Job? = null

    /** Chats already given a model-written title this session (tried once each). */
    private val named = mutableSetOf<String>()

    /** Reads the list. A chat that stopped working while not on screen becomes unread; while any works, it is read again soon. */
    suspend fun load() {
        val fresh = Chats.list(session.config)
        val running = fresh.filter { it.running }.map { it.id }.toSet()
        chats.filter { it.running && it.id !in running && it.id != onScreen() }.forEach { finishedElsewhere(it.id) }
        chats = fresh
        if (running.isNotEmpty() && poll?.isActive != true) poll = scope.launch {
            while (chats.any { it.running }) {
                delay(POLL_MS)
                runCatching { load() }
            }
        }
    }

    fun seen(id: String) {
        unread = unread - id
    }

    fun finishedElsewhere(id: String) {
        unread = unread + id
    }

    suspend fun rename(chat: Chat, title: String) {
        Chats.rename(session.config, chat.id, title)
        load()
    }

    suspend fun delete(chat: Chat) {
        Chats.delete(session.config, chat.id)
        load()
    }

    /** A copy of the whole chat, as a new chat. */
    suspend fun duplicate(chat: Chat): Chat = Chats.fork(session.config, chat.id, null).also { load() }

    /** A title for [chat] written by its model, for the rename dialog. */
    suspend fun suggestTitle(chat: Chat) = Titles.suggest(session.config, modelOf(chat), Chats.lines(session.config, chat.id))

    /** Once the first reply is in, names the chat after what it is about, unless the person named it. Returns the new title. */
    suspend fun nameIfNeeded(id: String, lines: List<Line>): String? {
        val chat = chats.firstOrNull { it.id == id } ?: return null
        val first = lines.firstOrNull { it.role == "user" }?.text ?: return null
        if (lines.none { it.role == "assistant" } || !Titles.isPlaceholder(chat.title, first) || !named.add(id)) return null
        return Titles.suggest(session.config, modelOf(chat), lines).takeIf(String::isNotEmpty)?.also { rename(chat, it) }
    }

    fun modelOf(chat: Chat) = chat.model.ifBlank { session.config.model }
}
