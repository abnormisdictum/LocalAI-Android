package app.localchat.chat

import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.localchat.Feedback
import app.localchat.Session
import app.localchat.agents.Agent
import app.localchat.browser.await
import app.localchat.core.ServerError
import app.localchat.core.Upload
import app.localchat.core.models
import app.localchat.core.tr
import app.localchat.inbox.Ask
import app.localchat.inbox.answer
import app.localchat.inbox.asks
import app.localchat.projects.Project
import app.localchat.projects.Projects
import app.localchat.projects.Waiting
import app.localchat.projects.chats
import app.localchat.server.Request
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.SendChannel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.filterNot
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import org.json.JSONObject

/** How many drops in a row, while a reply is being written, before the person is told the connection is down. */
private const val DROPS_SHOWN = 3

/** Replies meaning the server has no such chat for this user any more. */
private val GONE = setOf(403, 404)

private val FORKED get() = tr("This is a copy of the chat up to that message. The original is unchanged.")
private val BRANCHED get() = tr("This new chat goes on from the message you replied to, leaving out what came after. The original is unchanged.")

/**
 * The chat on screen: its transcript, whether a reply is being written, and everything the person can
 * do in it. The transcript comes from the server and its live events; the phone keeps none of it.
 *
 * All work for the open chat runs in [work], its own scope: opening another chat cancels all of it,
 * so nothing that finishes late can write into the chat that is shown by then. [lines] and the turn
 * state are written only on the main thread, in the order events arrive.
 *
 * [local] gives the lines a chat's browser wrote on this phone that the server doesn't have yet, and
 * [localWork] whether that browser is working now. [usual] is the setup new chats start with, if any.
 */
class Conversation(
    private val session: Session,
    private val list: ChatList,
    private val feedback: Feedback,
    private val scope: CoroutineScope,
    private val local: (chat: String) -> List<Line>,
    private val localWork: (chat: String) -> Boolean,
    private val usual: () -> Setup? = { null },
) {
    /** The open chat, kept fresh from the chat list (title, model); null on a new chat until its first message. */
    val current: Chat? get() = opened?.let { chat -> list.chats.firstOrNull { it.id == chat.id } ?: chat }

    /** The saved agent a new chat will talk to, if one was picked. */
    var agent by mutableStateOf<Agent?>(null); private set

    /** The project a new chat starts in, if one was picked (an agent with folders of its own takes none). */
    var project by mutableStateOf<Project?>(null)

    /** The setup a new chat starts from, once one was picked ([Setup.NONE]: the person wants none). */
    var setup by mutableStateOf<Setup?>(null); private set

    /** What is switched off in a new chat, as its setup and the person chose; an open chat's switches are on the server. */
    var switches by mutableStateOf(Switches())

    /** What the open chat waits for and does by itself: messages not read yet, its goal and its loops. */
    var now by mutableStateOf<Now?>(null); private set

    /** The sub-agents at work for the open chat. */
    var helpers by mutableStateOf(emptyList<Helper>()); private set

    /** Messages that wait for the model, the ones still on their way to the server last. */
    val pending get() = now?.pending.orEmpty() + leaving

    /** The line an opened search result shows, until the person sends something; 0 when the chat shows its end. */
    var found by mutableStateOf(0L); private set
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

    /**
     * Whether another message may go now. The one before has to be on the server first, so they arrive in
     * the order they were written, and a new chat is created only once.
     */
    val accepts get() = !sending && leaving.isEmpty()

    private var opened by mutableStateOf<Chat?>(null)

    /** The server runs a turn in the open chat, as its events and its chat record say. */
    private var turn by mutableStateOf(false)

    /** A message (or an edit, a regeneration) is on its way to the server. */
    private var sending by mutableStateOf(false)

    /** Messages on their way to the server while a reply runs. */
    private var leaving by mutableStateOf(emptyList<Pending>())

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
        if (agent == null && project == null) usual()?.let(::use) // a project brings tool choices of its own
    }

    /** Starts the new chat from [setup]: its model (while the server has it), thinking effort and switches. */
    fun use(setup: Setup) {
        this.setup = setup
        switches = setup.switches
        if (setup.model in session.models) session.selectModel(setup.model)
    }

    /** Starts from the usual setup once it is known, unless the person chose something meanwhile. */
    fun useUsual() {
        if (current == null && agent == null && setup == null && switches.untouched) usual()?.let(::use)
    }

    /** Which chat the server is asked about when tools are listed: the open one, or the new one as chosen so far. */
    val toolsOf get() = ToolsOf(current?.id, session.config.model, agent?.id.orEmpty(), switches)

    /**
     * Opens chat [id] again, as the app starts on the chat last open. It runs in the open chat's work,
     * so whatever the person opens meanwhile cancels it. A chat the server no longer has (deleted, or
     * not this user's) is forgotten and the new chat stays; when the server can't be reached, it is
     * kept for the next start and the error shows the usual way, from reading the chat list.
     */
    fun reopen(id: String) {
        work.launch {
            val chat = try {
                Chats.get(session.http, id)
            } catch (failure: CancellationException) {
                throw failure
            } catch (failure: Exception) {
                if (failure is ServerError && failure.code in GONE) session.rememberChat(null)
                return@launch
            }
            open(chat) // cancels this work, which ends with nothing left to run
        }
    }

    /** Shows [chat] and follows its live events; its transcript is read once the stream is connected. It shows the line [at], or its end (0). */
    fun open(chat: Chat, at: Long = 0) {
        show(chat)
        found = at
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
     * Sends a message with [files], to [aim] when it names a skill or an agent. [done] hears whether the
     * server has it (or the chat was left meanwhile); if not, the message is still the person's to send.
     * A reply quotes what it answers; one that branches goes to a new chat copied up to that message.
     */
    fun send(text: String, files: List<Upload> = emptyList(), aim: Aim = Aim(), done: (delivered: Boolean) -> Unit = {}) {
        val reply = replying
        replying = null
        found = 0
        val words = reply?.let { Quotes.join(it.quote, text) } ?: text
        if (reply?.branch == true) branch(reply.from, BRANCHED, onFailure = { done(false) }) { post(words, files, aim, done) } else post(words, files, aim) { delivered ->
            if (!delivered) replying = reply
            done(delivered)
        }
    }

    /**
     * Sends [text]. In a quiet chat it shows as sent at once and a reply starts; while a reply runs it
     * waits, and shows among the [pending] ones until the model reads it.
     */
    private fun post(text: String, files: List<Upload>, aim: Aim, done: (Boolean) -> Unit) {
        val carried = files.map { Attached(it.name, it.mime) }
        val line = Line("user", text, files = carried)
        val waits = Pending("", text, carried).takeIf { busy }
        if (waits != null) leaving = leaving + waits else {
            lines = lines + line
            sending = true
        }
        val lost = {
            if (waits != null) leaving = leaving.without(waits) else {
                lines = lines.without(line)
                sending = false
            }
            done(false)
        }
        attempt(lost) {
            val chat = current ?: created()
            val deliver: suspend () -> Unit = {
                val seen = ends
                val sent = try {
                    Chats.send(session.http, chat.id, text, files, aim)
                } catch (left: CancellationException) {
                    done(true)
                    throw left
                }
                done(true)
                arrived(chat, sent, line, waits, seen)
            }
            // A new chat is followed before its first message goes, so no event of the reply is missed.
            if (following) deliver() else follow(chat, First(deliver, lost))
        }
    }

    /** The server has the message: it runs now, or it waits, whatever the chat looked like when it was sent. */
    private suspend fun arrived(chat: Chat, sent: Sent, line: Line, waits: Pending?, seen: Int) {
        when {
            sent.started && waits == null -> posted(seen)
            sent.started -> { // the reply it waited for ended meanwhile
                leaving = leaving.without(waits!!)
                catchUp(chat)
            }
            else -> {
                if (waits == null) lines = lines.without(line)
                safely { look(chat) }
                waits?.let { leaving = leaving.without(it) }
                sending = false
            }
        }
    }

    /** This list without that very [item]; an equal one the person sent before stays. */
    private fun <T> List<T>.without(item: T) = filterNot { it === item }

    fun stop() = current?.let { chat -> attempt { Chats.stop(session.http, chat.id) } }

    /** Runs [call] on the open chat (a new one is created first), then reads how it stands; [lost] when it failed. */
    private fun change(lost: () -> Unit = {}, call: suspend (Chat) -> Unit) = attempt(lost) {
        val chat = ensureChat()
        call(chat)
        look(chat)
    }

    /** Gives the chat a goal: it goes on by itself, turn after turn, until it is reached. [lost] when the server didn't take it. */
    fun setGoal(text: String, lost: () -> Unit = {}) = change(lost) { chat ->
        try {
            Standing.setGoal(session.http, chat.id, text)
        } catch (refused: ServerError) {
            throw if (refused.code == 409) IllegalStateException(tr("Only a chat you started yourself can have a goal."), refused) else refused
        }
    }

    /** Pauses the goal, which stops the reply that works on it. */
    fun pauseGoal() = stop()

    fun resumeGoal() = change { Standing.resumeGoal(session.http, it.id) }

    fun clearGoal() = change { Standing.clearGoal(session.http, it.id) }

    /** Repeats [prompt] in this chat every [interval] ("" when the model asks for it). */
    fun startLoop(interval: String, prompt: String, lost: () -> Unit = {}) = change(lost) { chat ->
        try {
            Standing.startLoop(session.http, chat.id, interval, prompt)
        } catch (refused: ServerError) {
            throw if (refused.code == 400) IllegalStateException(tr("The server doesn't take that interval. Try a longer one, such as 5m or 2h."), refused) else refused
        }
    }

    fun runLoop(loop: Loop, on: Boolean) = change { Standing.runLoop(session.http, it.id, loop.id, on) }

    fun endLoop(loop: Loop) = change { Standing.endLoop(session.http, it.id, loop.id) }

    fun endLoops() = change { chat -> now?.loops.orEmpty().forEach { Standing.endLoop(session.http, chat.id, it.id) } }

    fun stopHelper(helper: Helper) = change { Standing.stopHelper(session.http, it.id, helper.id) }

    fun editPending(message: Pending, text: String) = change { Standing.editPending(session.http, it.id, message.id, text) }

    fun cancelPending(message: Pending) = change { Standing.cancelPending(session.http, it.id, message.id) }

    /** Starts a reply to the messages that wait, once none runs. */
    fun sendNow() = change { Standing.sendNow(session.http, it.id) }

    fun leaveQueue() = change { Standing.leaveQueue(session.http, it.id) }

    /** Adds a line written on this phone (by the browser) to what is shown. */
    fun append(line: Line) {
        lines = lines + line
    }

    /** Sends an edited version of one of your messages, keeping what it replies to; the chat runs again from it. */
    fun edit(line: Line, words: String) = current?.let { chat ->
        val at = lines.indexOf(line).takeIf { it >= 0 } ?: return@let
        val text = Quotes.split(line.text).first?.let { Quotes.join(it, words) } ?: words
        lines = lines.take(at) + line.copy(text = text)
        rerun { Chats.edit(session.http, chat.id, line.seq, text) }
    }

    /** Writes the last reply again: what came after your last message goes, and a new turn starts. */
    fun regenerate() = current?.let { chat ->
        lines = lines.take(lines.indexOfLast { it.role == "user" } + 1)
        rerun { Chats.regenerate(session.http, chat.id) }
    }

    /** Goes on from where the last reply failed, keeping what it did. */
    fun goOn() {
        current?.let { chat -> rerun { Chats.goOn(session.http, chat.id) } }
    }

    /** Copies the chat up to [line] into a new chat, and opens it. */
    fun fork(line: Line) = branch(line.seq, FORKED) {}

    /** Summarises the older part of the conversation for the model; the transcript stays whole. */
    fun compact() = current?.let { chat ->
        compacting = true
        attempt({ compacting = false }) {
            val (before, after) = Chats.compact(session.http, chat.id)
            stats = stats.copy(used = after)
            compacting = false
            feedback.notice = tr("The model now reads a summary of the older messages: %,d tokens became %,d. Every message stays here to read.").format(before, after)
        }
    }

    /** Clears what the model remembers of the open chat; the transcript is read again after it. */
    fun clear() = current?.let { chat ->
        attempt { Chats.clear(session.http, chat.id); stats = stats.copy(used = 0); catchUp(chat) }
    }

    /** Picks the model for a new chat, or moves the open chat to it (its history stays). */
    fun switchModel(model: String) {
        session.selectModel(model)
        current?.let { chat -> attempt { Chats.switchModel(session.http, chat.id, model); list.load() } }
    }

    suspend fun settings() = current?.let { Chats.settings(session.http, it.id) } ?: ChatSettings()

    suspend fun saveSettings(settings: ChatSettings) = current?.let { Chats.saveSettings(session.http, it.id, settings) }

    /** Puts the open chat in [projectId] ("" takes it out of its project); the server allows it only while no reply runs. */
    fun moveTo(projectId: String) = current?.let { chat -> attempt { Projects.move(session.http, chat.id, projectId); list.load() } }

    /** Sets the other projects the open chat reads from. */
    fun pull(projectIds: List<String>) = current?.let { chat -> attempt { Projects.pull(session.http, chat.id, projectIds); list.load() } }

    /** Answers [ask] with yes or no; then what waits is read again. */
    fun answer(ask: Ask, yes: Boolean) = (if (yes) ask.yes else ask.no)?.let { call -> settle { session.http.answer(call) } }

    /** Answers [ask], a question, with [words]. */
    fun answer(ask: Ask, words: String) = ask.reply?.let { call -> settle { session.http.answer(call, words) } }

    private fun settle(call: suspend () -> Unit) = current?.let { chat ->
        attempt {
            call()
            look(chat)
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
        setup = null
        switches = Switches()
        now = null
        helpers = emptyList()
        leaving = emptyList()
        found = 0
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
            val copy = Chats.fork(session.http, chat.id, seq)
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

    /** Creates the new chat on the server, as its setup and the person's switches say; it is the open chat from then on. */
    private suspend fun created(): Chat {
        val http = session.http
        // A setup may name tools that are gone by now, and the server refuses a chat that does.
        val known = if (switches.untouched) switches else switches.known(Tools.of(http, ToolsOf(null, http.config.model, agent?.id.orEmpty())))
        val chat = Chats.create(http, agent?.id, projectId = project?.id, switches = known)
        val effort = setup?.effort.orEmpty()
        place(chat)
        list.load()
        if (effort.isNotEmpty()) Chats.saveSettings(http, chat.id, ChatSettings(reasoningEffort = effort))
        return chat
    }

    /** Runs [call], which starts a new turn on the server (an edit, a regeneration), unless its answer says there was none to start. */
    private fun rerun(call: suspend () -> JSONObject) {
        sending = true
        attempt({ sending = false }) {
            val seen = ends
            if (call().optBoolean("started", true)) posted(seen) else sending = false
        }
    }

    /** The server started a turn: it runs from now on, unless it already came and went. */
    private fun posted(seen: Int) {
        if (ends == seen) turn = true
        sending = false
    }

    /** What to do once a chat's events are followed ([run]), or if they never can be ([lost]). */
    private class First(val run: suspend () -> Unit, val lost: () -> Unit)

    /**
     * Follows the chat's live events; [first] (sending the first message) runs once listening, so its
     * reply is never missed. A dropped stream comes back by itself (see [ChatFeed]); the person hears
     * of it only when it stays down while a reply is being written, and that goes once it is back.
     */
    private fun follow(chat: Chat, first: First? = null) {
        following = true
        val glances = Channel<Unit>(Channel.CONFLATED)
        // Beside the stream, so the words of a reply never wait for it; several reasons at once are one look.
        work.launch { for (glance in glances) safely { look(chat) } }
        var waiting = first
        work.launch {
            var shown: String? = null
            try {
                ChatFeed.of(session.http, chat.id).collect { event ->
                    when (event) {
                        is ChatEvent.Connected -> {
                            shown?.let(feedback::clear)
                            shown = null
                            waiting?.let { waiting = null; safely(it.lost) { it.run() } }
                            if (!event.caughtUp) catchUp(chat)
                        }
                        is ChatEvent.Dropped -> {
                            pace.interrupted()
                            if (event.times >= DROPS_SHOWN && busy && shown == null) {
                                feedback.fail(event.cause)
                                shown = feedback.error
                            }
                        }
                        else -> apply(chat, event, glances)
                    }
                }
            } catch (refused: ServerError) {
                following = false
                turn = false
                sending = false
                feedback.fail(refused)
                waiting?.lost?.invoke()
            }
        }
    }

    private suspend fun apply(chat: Chat, event: ChatEvent, glances: SendChannel<Unit>) {
        when (event) {
            is ChatEvent.TurnStart -> {
                turn = true
                sending = false
                fresh = true
                pace.turnStarted()
                if (now?.queue != null || pending.isNotEmpty()) catchUp(chat) // what waited may be what it runs
            }
            is ChatEvent.Text -> add(Line("assistant", event.text, turn = event.turn))
            is ChatEvent.Reasoning -> add(Line("reasoning", event.text, turn = event.turn))
            is ChatEvent.Tool -> if (event.done) {
                lines = lines.finish(event.line)
                if (event.line.card != null) glances.trySend(Unit) // a proposal shows while the turn goes on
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
            // The server saves the words so far before it hands over what waited, so reading again loses none.
            is ChatEvent.Delivered, ChatEvent.Changed -> catchUp(chat)
            ChatEvent.Standing, ChatEvent.Waiting -> glances.trySend(Unit)
            ChatEvent.Cleared -> {
                stats = stats.copy(used = 0)
                catchUp(chat)
            }
            is ChatEvent.Request -> {
                stats += event.usage
                pace.requestEnded()
            }
            is ChatEvent.Compacted -> stats = stats.copy(used = event.after)
            is ChatEvent.Connected, is ChatEvent.Dropped -> Unit // the stream's own, handled where it is followed
        }
    }

    /** Adds streamed words to the last line of the same kind, or starts a new one (always at the start of a turn). */
    private fun add(words: Line) {
        lines = if (fresh) lines + words else lines.extend(words.role, words.text, words.turn)
        fresh = false
        pace.piece()
    }

    /**
     * The transcript as the server has it (plus lines this phone's browser hasn't saved yet), how the
     * chat stands and whether a turn runs: what streamed events add up to, from the source.
     */
    private suspend fun catchUp(chat: Chat) = safely {
        coroutineScope {
            val look = async { Standing.look(session.http, chat.id) }
            val read = Chats.lines(session.http, chat.id)
            val fresh = look.await()
            // Together, so a reply that ended never shows as one still being written.
            lines = read + local(chat.id)
            turn = fresh.now.chat.running
            show(chat, fresh)
        }
    }

    /** Reads how the chat stands apart from its transcript. */
    private suspend fun look(chat: Chat) = show(chat, Standing.look(session.http, chat.id))

    /** Shows [look]: what waits, the goal and the loops, who helps, and what the chat waits on the person for. Answered asks already known aren't read again. */
    private suspend fun show(chat: Chat, look: Glance) {
        val fresh = look.now
        now = fresh
        helpers = look.helpers
        if (fresh.chat.window > 0) stats = stats.copy(window = fresh.chat.window)
        asks = session.http.asks(chat.id, lines, look, asks)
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
