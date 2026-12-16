package app.localchat

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

import androidx.compose.runtime.mutableStateOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** How many times in a row the live stream may drop before the app gives up and says so. */
private const val MAX_RECONNECTS = 5

/**
 * The chat on screen: its transcript, whether a reply is being written, and everything the person can
 * do in it. The transcript comes from the server and its live events; the phone keeps none of it.
 */
class Conversation(
    private val session: Session,
    private val list: ChatList,
    private val feedback: Feedback,
    private val scope: CoroutineScope,
) {
    /** The open chat, kept fresh from the chat list (title, model); null on a new chat until its first message. */
    val current: Chat? get() = opened?.let { chat -> list.chats.firstOrNull { it.id == chat.id } ?: chat }

    /** The saved agent a new chat will talk to, if one was picked. */
    var agent by mutableStateOf<Agent?>(null); private set
    var lines by mutableStateOf(emptyList<Line>()); private set
    var busy by mutableStateOf(false); private set

    private var opened by mutableStateOf<Chat?>(null)
    private var stream: Job? = null

    /** Starts a fresh chat; with an agent, the first message goes to that saved agent. */
    fun newChat(agent: Agent? = null) {
        stream?.cancel()
        this.agent = agent
        opened = null
        lines = emptyList()
        busy = false
    }

    /** Shows [chat] and follows its live events; [unsaved] lines and [working] come from a browser on this phone. */
    fun open(chat: Chat, unsaved: List<Line> = emptyList(), working: Boolean = false) {
        newChat()
        opened = chat
        busy = working
        feedback.attempt { lines = Chats.lines(session.config, chat.id) + unsaved }
        follow(chat) {}
    }

    /** The open chat, created on the server first when this is a new one. */
    suspend fun ensureChat(): Chat = current ?: Chats.create(session.config, agent?.id).also { opened = it; list.load() }

    /** Sends a message with [files]; [sent] runs once the server has them, or the sending failed. */
    fun send(text: String, files: List<Upload> = emptyList(), sent: () -> Unit = {}) {
        lines = lines + Line("user", text, files = files.map { Attached(it.name, it.mime) })
        busy = true
        feedback.attempt({ idle(); sent() }) {
            val chat = ensureChat()
            val post: suspend () -> Unit = { try { Chats.send(session.config, chat.id, text, files) } finally { sent() } }
            if (stream?.isActive == true) post() else follow(chat, post)
            list.load()
        }
    }

    fun stop() = current?.let { chat -> feedback.attempt { Chats.stop(session.config, chat.id) } }

    /** Adds a line written on this phone (by the browser) to what is shown. */
    fun append(line: Line) {
        lines = lines + line
    }

    /** For replies written on this phone: whether one is being written now. */
    fun working(on: Boolean) {
        busy = on
    }

    /** Sends an edited version of one of your messages; the chat runs again from it. */
    fun edit(line: Line, text: String) = current?.let { chat ->
        val at = lines.indexOf(line).takeIf { it >= 0 } ?: return@let
        lines = lines.take(at) + line.copy(text = text)
        busy = true
        feedback.attempt(::idle) { Chats.edit(session.config, chat.id, line.seq, text) }
    }

    /** Writes the last reply again: what came after your last message goes, and a new turn starts. */
    fun regenerate() = current?.let { chat ->
        lines = lines.take(lines.indexOfLast { it.role == "user" } + 1)
        busy = true
        feedback.attempt(::idle) { Chats.regenerate(session.config, chat.id) }
    }

    /** Copies the chat up to [line] into a new chat, and opens it. */
    fun fork(line: Line) = current?.let { chat ->
        feedback.attempt {
            val copy = Chats.fork(session.config, chat.id, line.seq)
            list.load()
            open(copy)
            feedback.notice = "This is a copy of the chat up to that message. The original is unchanged."
        }
    }

    /** Runs a command on the open chat (clear, compact); the transcript is read again after it. */
    fun command(run: suspend (ServerConfig, String) -> Unit) = current?.let { chat ->
        feedback.attempt { run(session.config, chat.id); lines = Chats.lines(session.config, chat.id) }
    }

    /** Picks the model for a new chat, or moves the open chat to it (its history stays). */
    fun switchModel(model: String) {
        session.selectModel(model)
        current?.let { chat -> feedback.attempt { Chats.switchModel(session.config, chat.id, model); list.load() } }
    }

    suspend fun settings() = current?.let { Chats.settings(session.config, it.id) } ?: ChatSettings()

    fun saveSettings(settings: ChatSettings) = current?.let { chat -> feedback.attempt { Chats.saveSettings(session.config, chat.id, settings) } }

    private fun idle() {
        busy = false
    }

    /**
     * Follows the chat's live events; [onOpen] runs once listening, so its reply is never missed.
     * The stream stays open between turns, so the phone sleeping or a network switch drops it now and
     * then. That is not the person's problem: reconnect quietly and resume after the last event; the
     * server replays what was missed, or says "resync" when it can't, and only then is the transcript
     * read again. Speak up only when the server refuses, or a reply is waiting and the link can't return.
     */
    private fun follow(chat: Chat, onOpen: suspend () -> Unit) {
        stream?.cancel()
        stream = scope.launch {
            var opened = false
            var failures = 0
            var last = ""
            while (true) {
                val dropped = runCatching {
                    Chats.events(session.config, chat.id, after = last) {
                        failures = 0
                        when {
                            !opened -> {
                                opened = true
                                // Sent once only, even if the stream reconnects later.
                                runCatching { onOpen() }.onFailure { feedback.fail(it); idle() }
                            }
                            last.isEmpty() -> catchUp(chat) // no turn was running: nothing to replay, but one may have run meanwhile
                        }
                    }.collect { event ->
                        if (event.id.isNotEmpty()) last = event.id
                        if (event.kind == "resync") catchUp(chat) else apply(chat, event)
                    }
                }.exceptionOrNull()
                if (dropped is CancellationException) throw dropped
                if (dropped is ServerError || ++failures > MAX_RECONNECTS) {
                    if (dropped != null && (busy || dropped is ServerError)) feedback.fail(dropped)
                    idle()
                    return@launch
                }
                delay(1_000L * failures)
            }
        }
    }

    private fun apply(chat: Chat, event: ChatEvent) {
        when (event.kind) {
            "turn_start" -> busy = true
            "text" -> lines = lines.extend("assistant", event.text)
            "reasoning" -> lines = lines.extend("reasoning", event.text)
            "tool_start" -> lines = lines + Line("tool", event.text)
            "tool_end" -> lines = lines.finish(event.text)
            "error" -> feedback.fail(event.text)
            "turn_end", "cleared", "compacted" -> settle(chat)
        }
    }

    /** At the end of a turn the server's transcript replaces the streamed copy, and a new chat gets its name. */
    private fun settle(chat: Chat) = feedback.attempt {
        catchUp(chat)
        idle()
        list.load()
        runCatching { list.nameIfNeeded(chat.id, lines) } // a title is a nicety, never worth an error
    }

    /** The transcript as the server has it, when streamed events are not enough. */
    private suspend fun catchUp(chat: Chat) {
        lines = Chats.lines(session.config, chat.id)
        if (busy && lines.lastOrNull()?.role != "user") idle()
    }
}
