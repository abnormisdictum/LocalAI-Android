package app.localchat

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.job
import kotlinx.coroutines.launch

/** How many drops in a row, while a reply is being written, before the person is told the connection is down. */
private const val DROPS_SHOWN = 3

/** Replies meaning the server has no such chat for this user any more. */
private val GONE = setOf(403, 404)

private const val FORKED = "This is a copy of the chat up to that message. The original is unchanged."
private const val BRANCHED = "This new chat goes on from the message you replied to, leaving out what came after. The original is unchanged."

/**
 * The chat on screen: its transcript, whether a reply is being written, and everything the person can
 * do in it. The transcript comes from the server and its live events; the phone keeps none of it.
 *
 * All work for the open chat runs in [work], its own scope: opening another chat cancels all of it,
 * so nothing that finishes late can write into the chat that is shown by then. [lines] and the turn
 * state are written only on the main thread, in the order events arrive.
 *
 * [local] gives the lines a chat's browser wrote on this phone that the server doesn't have yet, and
 * [localWork] whether that browser is working now.
 */
class Conversation(
    private val session: Session,
    private val list: ChatList,
    private val feedback: Feedback,
    private val scope: CoroutineScope,
    private val local: (chat: String) -> List<Line>,
    private val localWork: (chat: String) -> Boolean,
) {
    /** The open chat, kept fresh from the chat list (title, model); null on a new chat until its first message. */
    val current: Chat? get() = opened?.let { chat -> list.chats.firstOrNull { it.id == chat.id } ?: chat }

    /** The saved agent a new chat will talk to, if one was picked. */
    var agent by mutableStateOf<Agent?>(null); private set

    /** The project a new chat starts in, if one was picked (an agent with folders of its own takes none). */
    var project by mutableStateOf<Project?>(null)
    var lines by mutableStateOf(emptyList<Line>()); private set

    /** The message the next one replies to, once the person picked one; it belongs to this chat only. */
    var replying by mutableStateOf<Reply?>(null)

    /** How full the model's context is, and what the requests seen since the chat was opened used. */
    var stats by mutableStateOf(ContextStats()); private set

    /** Times the reply being written. */
    var pace = Pace(); private set

    /** What the open chat waits on the person for (proposals, commands, sub-agents' questions), answered ones included. */
    var asks by mutableStateOf(emptyList<Ask>()); private set

    /** True while the server summarises the older part of the conversation. */
    var compacting by mutableStateOf(false); private set

    /** True while a reply is being written: the server runs a turn, a message is on its way to start one, or this phone's browser works. */
    val busy get() = turn || sending || opened?.let { localWork(it.id) } == true

    private var opened by mutableStateOf<Chat?>(null)

    /** The server runs a turn in the open chat, as its events and its chat record say. */
    private var turn by mutableStateOf(false)

    /** A message (or an edit, a regeneration) is on its way to the server. */
    private var sending by mutableStateOf(false)

    /** A turn just started: its first words begin a reply of their own rather than adding to the last one. */
    private var fresh = false

    /** Turns that ended so far, to tell whether a reply already came and went while a message was being sent. */
    private var ends = 0
    private var following = false
    private var work = child()

    /** Starts a fresh chat; with an agent, the first message goes to that saved agent; with a project, it starts there. */
    fun newChat(agent: Agent? = null, project: Project? = null) {
        show(null)
        this.agent = agent
        this.project = project.takeUnless { agent?.fenced == true }
    }

    /**
     * Opens chat [id] again, as the app starts on the chat last open. It runs in the open chat's work,
     * so whatever the person opens meanwhile cancels it. A chat the server no longer has (deleted, or
     * not this user's) is forgotten and the new chat stays; when the server can't be reached, it is
     * kept for the next start and the error shows the usual way, from reading the chat list.
     */
    fun reopen(id: String) {
        work.launch {
            val chat = try {
                Chats.get(session.config, id)
            } catch (failure: CancellationException) {
                throw failure
            } catch (failure: Exception) {
                if (failure is ServerError && failure.code in GONE) session.rememberChat(null)
                return@launch
            }
            open(chat) // cancels this work, which ends with nothing left to run
        }
    }

    /** Shows [chat] and follows its live events; its transcript is read once the stream is connected. */
    fun open(chat: Chat) {
        show(chat)
        follow(chat)
    }

    /** The open chat [old] goes on as [next] (saved again under a new id): what is shown stays until it is read again. */
    fun replaced(old: String, next: Chat) {
        if (opened?.id != old) return
        val kept = lines
        open(next)
        lines = kept
    }

    /** Runs [call] for the open chat, as something the person asked for; it ends when the chat is left. */
    fun attempt(onFailure: () -> Unit = {}, call: suspend () -> Unit) = feedback.attempt(onFailure, work, call)

    /** The open chat, created on the server first when this is a new one, and followed from then on. */
    suspend fun ensureChat(): Chat = current ?: created().also { follow(it) }

    /**
     * Sends a message with [files]; [sent] runs once the server has them, or the sending failed. A
     * reply quotes what it answers; one that branches goes to a new chat copied up to that message.
     */
    fun send(text: String, files: List<Upload> = emptyList(), sent: () -> Unit = {}) {
        val reply = replying
        replying = null
        val words = reply?.let { Quotes.join(it.quote, text) } ?: text
        if (reply?.branch == true) branch(reply.from, BRANCHED, onFailure = sent) { post(words, files, sent) } else post(words, files, sent)
    }

    private fun post(text: String, files: List<Upload>, sent: () -> Unit) {
        lines = lines + Line("user", text, files = files.map { Attached(it.name, it.mime) })
        sending = true
        attempt({ sending = false; sent() }) {
            val chat = current ?: created()
            val post: suspend () -> Unit = {
                val seen = ends
                val reply = try { Chats.send(session.config, chat.id, text, files) } finally { sent() }
                posted(reply.ownTurn, seen)
            }
            // A new chat is followed before its first message goes, so no event of the reply is missed.
            if (following) post() else follow(chat, post)
        }
    }

    fun stop() = current?.let { chat -> attempt { Chats.stop(session.config, chat.id) } }

    /** Adds a line written on this phone (by the browser) to what is shown. */
    fun append(line: Line) {
        lines = lines + line
    }

    /** Sends an edited version of one of your messages, keeping what it replies to; the chat runs again from it. */
    fun edit(line: Line, words: String) = current?.let { chat ->
        val at = lines.indexOf(line).takeIf { it >= 0 } ?: return@let
        val text = Quotes.split(line.text).first?.let { Quotes.join(it, words) } ?: words
        lines = lines.take(at) + line.copy(text = text)
        rerun { Chats.edit(session.config, chat.id, line.seq, text) }
    }

    /** Writes the last reply again: what came after your last message goes, and a new turn starts. */
    fun regenerate() = current?.let { chat ->
        lines = lines.take(lines.indexOfLast { it.role == "user" } + 1)
        rerun { Chats.regenerate(session.config, chat.id) }
    }

    /** Copies the chat up to [line] into a new chat, and opens it. */
    fun fork(line: Line) = branch(line.seq, FORKED) {}

    /** Summarises the older part of the conversation for the model; the transcript stays whole. */
    fun compact() = current?.let { chat ->
        compacting = true
        attempt({ compacting = false }) {
            val (before, after) = Chats.compact(session.config, chat.id)
            stats = stats.copy(used = after)
            compacting = false
            feedback.notice = "The model now reads a summary of the older messages: %,d tokens became %,d. Every message stays here to read.".format(before, after)
        }
    }

    /** Clears what the model remembers of the open chat; the transcript is read again after it. */
    fun clear() = current?.let { chat ->
        attempt { Chats.clear(session.config, chat.id); stats = stats.copy(used = 0); catchUp(chat) }
    }

    /** Picks the model for a new chat, or moves the open chat to it (its history stays). */
    fun switchModel(model: String) {
        session.selectModel(model)
        current?.let { chat -> attempt { Chats.switchModel(session.config, chat.id, model); list.load() } }
    }

    suspend fun settings() = current?.let { Chats.settings(session.config, it.id) } ?: ChatSettings()

    fun saveSettings(settings: ChatSettings) = current?.let { chat -> attempt { Chats.saveSettings(session.config, chat.id, settings) } }

    /** Puts the open chat in [projectId] ("" takes it out of its project); the server allows it only while no reply runs. */
    fun moveTo(projectId: String) = current?.let { chat -> attempt { Projects.move(session.config, chat.id, projectId); list.load() } }

    /** Sets the other projects the open chat reads from. */
    fun pull(projectIds: List<String>) = current?.let { chat -> attempt { Projects.pull(session.config, chat.id, projectIds); list.load() } }

    /** Answers [ask] with yes or no; then what waits is read again. */
    fun answer(ask: Ask, yes: Boolean) = (if (yes) ask.yes else ask.no)?.let { call -> settle { Asks.answer(session.config, call) } }

    /** Answers [ask], a question, with [words]. */
    fun answer(ask: Ask, words: String) = ask.reply?.let { call -> settle { Asks.answer(session.config, call, words) } }

    private fun settle(call: suspend () -> Unit) = current?.let { chat ->
        attempt {
            call()
            readAsks(chat)
        }
    }

    /** Leaves whatever was open and shows [chat] (null: a new chat), with nothing of the last one carried over. */
    private fun show(chat: Chat?) {
        work.cancel()
        work = child()
        following = false
        place(chat)
        agent = null
        project = null
        replying = null
        stats = ContextStats(window = chat?.window ?: 0)
        pace = Pace()
        asks = emptyList()
        compacting = false
        lines = emptyList()
        turn = chat?.running == true
        sending = false
    }

    /** Copies the open chat up to line [seq] into a new chat, opens it with [notice], then runs [then] there. */
    private fun branch(seq: Long, notice: String, onFailure: () -> Unit = {}, then: () -> Unit) = current?.let { chat ->
        feedback.attempt(onFailure) {
            val copy = Chats.fork(session.config, chat.id, seq)
            list.load()
            open(copy)
            feedback.notice = notice
            then()
        }
    }

    /** Makes [chat] the open one, and remembers it for the next start. */
    private fun place(chat: Chat?) {
        opened = chat
        session.rememberChat(chat?.id)
    }

    private fun child() = CoroutineScope(scope.coroutineContext + SupervisorJob(scope.coroutineContext.job))

    /** Creates the new chat on the server; it is the open chat from then on. */
    private suspend fun created(): Chat = Chats.create(session.config, agent?.id, projectId = project?.id).also {
        place(it)
        list.load()
    }

    /** Runs [call], which starts a new turn on the server (an edit, a regeneration). */
    private fun rerun(call: suspend () -> Unit) {
        sending = true
        attempt({ sending = false }) {
            val seen = ends
            call()
            posted(ownTurn = true, seen)
        }
    }

    /** The server has the message: its turn runs from now on, unless that turn already came and went. */
    private fun posted(ownTurn: Boolean, seen: Int) {
        if (ownTurn && ends == seen) turn = true
        sending = false
    }

    /**
     * Follows the chat's live events; [first] (sending the first message) runs once listening, so its
     * reply is never missed. A dropped stream comes back by itself (see [ChatFeed]); the person hears
     * of it only when it stays down while a reply is being written, and that goes once it is back.
     */
    private fun follow(chat: Chat, first: (suspend () -> Unit)? = null) {
        following = true
        var pending = first
        work.launch {
            var shown: String? = null
            try {
                ChatFeed.of(session.config, chat.id).collect { event ->
                    when (event) {
                        is ChatEvent.Connected -> {
                            shown?.let(feedback::clear)
                            shown = null
                            pending?.let { post -> pending = null; safely({ sending = false }) { post() } }
                            if (!event.caughtUp) catchUp(chat)
                        }
                        is ChatEvent.Dropped -> {
                            pace.interrupted()
                            if (event.times >= DROPS_SHOWN && busy && shown == null) {
                                feedback.fail(event.cause)
                                shown = feedback.error
                            }
                        }
                        else -> apply(chat, event)
                    }
                }
            } catch (refused: ServerError) {
                following = false
                turn = false
                sending = false
                feedback.fail(refused)
            }
        }
    }

    private suspend fun apply(chat: Chat, event: ChatEvent) {
        when (event) {
            is ChatEvent.TurnStart -> {
                turn = true
                sending = false
                fresh = true
                pace.turnStarted()
            }
            is ChatEvent.Text -> add(Line("assistant", event.text, turn = event.turn))
            is ChatEvent.Reasoning -> add(Line("reasoning", event.text, turn = event.turn))
            is ChatEvent.Tool -> if (event.done) {
                lines = lines.finish(event.line)
                if (event.line.card != null) safely { readAsks(chat) } // a proposal shows while the turn goes on
            } else {
                lines = lines + event.line
                fresh = false
                pace.requestEnded()
            }
            is ChatEvent.Failed -> feedback.fail(event.text)
            ChatEvent.TurnEnd -> {
                ends++
                catchUp(chat)
                named(chat)
            }
            ChatEvent.Changed -> catchUp(chat)
            ChatEvent.Cleared -> {
                stats = stats.copy(used = 0)
                catchUp(chat)
            }
            is ChatEvent.Request -> {
                stats += event.usage
                pace.requestEnded()
            }
            is ChatEvent.Compacted -> stats = stats.copy(used = event.after)
            ChatEvent.Waiting -> safely { readAsks(chat) }
            else -> Unit
        }
    }

    /** Adds streamed words to the last line of the same kind, or starts a new one (always at the start of a turn). */
    private fun add(words: Line) {
        lines = if (fresh) lines + words else lines.extend(words.role, words.text, words.turn)
        fresh = false
        pace.piece()
    }

    /**
     * The transcript as the server has it (plus lines this phone's browser hasn't saved yet), and
     * whether a turn runs: what streamed events add up to, from the source.
     */
    private suspend fun catchUp(chat: Chat) = safely {
        val transcript = Chats.lines(session.config, chat.id)
        val now = Chats.get(session.config, chat.id)
        lines = transcript + local(chat.id)
        turn = now.running
        if (now.window > 0) stats = stats.copy(window = now.window)
        readAsks(chat)
    }

    /** What the chat waits on, from the server; answered asks already known aren't read again. */
    private suspend fun readAsks(chat: Chat) {
        asks = Asks.of(session.config, chat.id, lines, asks)
    }

    /** At the end of a turn the side panel learns of it, and a new chat gets its name; neither belongs to the open chat. */
    private fun named(chat: Chat) {
        val transcript = lines
        feedback.report {
            list.load()
            runCatching { list.nameIfNeeded(chat.id, transcript) } // a title is a nicety, never worth an error
        }
    }

    /** Runs [call] inside the stream's work: a failure is shown, and the stream goes on. */
    private suspend fun safely(onFailure: () -> Unit = {}, call: suspend () -> Unit) {
        try {
            call()
        } catch (failure: CancellationException) {
            throw failure
        } catch (failure: Exception) {
            feedback.fail(failure)
            onFailure()
        }
    }
}
