package app.localchat.talk

import android.content.Context
import android.media.MediaRecorder
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.localchat.agents.Agents
import app.localchat.chat.Chat
import app.localchat.chat.Chats
import app.localchat.chat.ReadAloud
import app.localchat.chat.Standing
import app.localchat.chat.Thinking
import app.localchat.chat.Titles
import app.localchat.core.Errors
import app.localchat.core.Http
import app.localchat.core.Upload
import app.localchat.core.models
import app.localchat.core.text
import app.localchat.core.tr
import app.localchat.inbox.Ask
import app.localchat.inbox.answer
import app.localchat.inbox.asks
import app.localchat.inbox.saysYes
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.asFlow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** How long to wait for someone to start speaking. */
const val WAIT_MS = 8_000L

/** Said instead of what waits for an answer while the phone is locked: only its owner may give one. */
private val UNLOCK get() = tr("Something waits for your answer. Unlock the phone to see it.")

/** How long after one soft tick the next comes, while a reply is waited for. */
private const val TICK_MS = 3_000L

/**
 * One spoken conversation with the Talk assistant, on Talk's own server and settings only: listen
 * until a pause, turn the speech into text, send it to a talk thread, show the reply as it is written,
 * read each piece aloud as soon as it is done (through every turn of the reply), read out what the
 * thread waits on the person for (answered by a spoken yes or no), and (when set) listen again. The person stops a reply
 * by talking over it or tapping, as they chose. Whoever they talked with last answers. A talk opened
 * on a thread ([threadId]) carries on there; otherwise it carries on in the last thread with whoever
 * answers while that is recent, or starts a new one. With [live] settings it is held in the app's own chat
 * [threadId] instead, and leaves Talk's settings and threads alone. When it [speaksFirst], it begins by
 * reading that chat's last answer aloud. Nothing of the conversation is kept on the phone.
 */
class Talk(private val context: Context, private val scope: CoroutineScope, private val threadId: String? = null, private val live: TalkSettings? = null, private val speaksFirst: Boolean = false) {
    enum class Phase { STARTING, LISTENING, THINKING, ANSWERING, DONE }

    /** How a reply ended: in full, in full with the model ending the talk (a goodbye), or stopped by the person's voice or a tap. */
    private enum class Ending { FULL, GOODBYE, VOICE, TAP }

    private val store = TalkStore.of(context)
    private val settings = live ?: store.load()
    /** Talk's own server. */
    val connection: Http = settings.http
    private val threads = TalkThreads(store, settings)

    var target by mutableStateOf(settings.target); private set
    var phase by mutableStateOf(Phase.STARTING); private set
    var heard by mutableStateOf(""); private set
    var reply by mutableStateOf(""); private set
    var problem by mutableStateOf<String?>(null); private set

    /** What the model does for the reply, and what the voice does, each null while it does nothing. */
    private var model by mutableStateOf<Doing?>(null)
    private var voice by mutableStateOf<Doing?>(null)

    /** What the talk is doing now, to show; null when nothing goes on. */
    val doing get() = when (phase) {
        Phase.LISTENING -> Doing.Listening
        Phase.THINKING, Phase.ANSWERING -> Doing.of(model, voice)
        else -> null
    }

    /** When what was said last went to the model, on the phone's running clock. */
    var askedAt by mutableStateOf(0L); private set

    /** What the thread waits on the person for, read out after the reply; a yes or no (or an answer) said next answers the first. */
    var asks by mutableStateOf(emptyList<Ask>()); private set

    /** Why the last reply stopped before its end, when the person may not know (it heard a voice). */
    var note by mutableStateOf<String?>(null); private set

    /** The model said goodbye and it was read aloud: the talk is over, and its window closes by itself. */
    var saidGoodbye by mutableStateOf(false); private set

    /** Whether the answer the talk began with was read aloud to its end. */
    private var begunAloud by mutableStateOf(false)

    /** Whether nothing is left to see or say, so that the window closes by itself (hands-free, as when driving): a goodbye was heard, or nobody said anything and nothing went wrong or stayed unread. */
    val over get() = phase == Phase.DONE && problem == null && (saidGoodbye || heard.isEmpty() && (reply.isEmpty() || begunAloud))

    /** Whether it is held in a chat of the app, with whoever that chat talks to. */
    val inChat get() = live != null

    /** The thread this talk is in, once known. */
    var thread by mutableStateOf<Chat?>(null); private set

    /** This talk's threads, per who answers, so switching back returns to the same one. */
    private val talked = mutableMapOf<String, Chat>()

    /** Whether names and errors show as the server gives them. */
    val advanced get() = settings.advanced

    /** Whether a tap on the talk window, or talking over the reply, stops it. */
    val tapToInterrupt get() = settings.tapToInterrupt
    val talkOver get() = settings.talkOver

    /** While the microphone is off nothing is heard, and the talk waits however long that takes. */
    var muted by mutableStateOf(false)

    /** How loud it is around the phone now, from 0 to 1. */
    var level by mutableFloatStateOf(0f); private set

    /** Goes with what is said next. */
    private var pictures = emptyList<Upload>()

    /** Whether the talk has said what it [speaksFirst] about; it says it once. */
    private var begun = false

    private var job: Job? = null
    private var speaking: Job? = null
    private var ticking: Job? = null
    private val taps = Channel<Unit>(Channel.CONFLATED)

    /**
     * Starts listening; also starts a new round once a talk is done. Its work runs off the main thread,
     * and only after the last round has wholly ended, so nothing of it is left to change what is shown.
     */
    fun start() {
        if (job?.isActive == true && phase != Phase.DONE) return
        val last = job
        job = scope.launch(Dispatchers.Default) {
            last?.cancelAndJoin()
            heard = ""
            reply = ""
            problem = null
            note = null
            saidGoodbye = false
            begunAloud = false
            phase = Phase.STARTING
            run()
        }
    }

    /** Ends the talk; what was said so far stays in the thread, and a reply being written is stopped on the server too. */
    fun stop() {
        job?.cancel()
        phase = Phase.DONE
    }

    /** Stops reading this reply aloud, and ticking while it is waited for; the text keeps coming. */
    fun quiet() {
        speaking?.cancel()
        ticking?.cancel()
    }

    /** Stops the reply (text and voice) and listens again: a tap on the talk window. */
    fun interrupt() {
        taps.trySend(Unit)
    }

    /** Sends [picture] along with what the person says next. */
    fun show(picture: Upload) {
        pictures = pictures + picture
    }

    /** Answers from [next] on, and from now on in other talks too. */
    fun choose(next: Target) {
        target = next
        if (live == null) store.update { it.answeredBy(next) }
    }

    /** Who can answer: the saved agents on Talk's server, then its models. */
    suspend fun targets(): List<Target> = withContext(Dispatchers.IO) {
        runCatching { Agents.list(connection).map { Target(it.model, it.id, it.name) } }.getOrDefault(emptyList()) + connection.models().map { Target(it) }
    }

    private suspend fun run() = Mic.use {
        try {
            check(connection.config.baseUrl.isNotBlank()) { tr("Set up Talk's server first, in Settings › Talk assistant.") }
            overOtherSound(context) {
                opened()
                converse()
            }
        } catch (failure: CancellationException) {
            throw failure
        } catch (failure: Exception) {
            problem = Errors.describe(failure, settings.advanced)
        } finally {
            phase = Phase.DONE
        }
    }

    /** A talk opened on a thread carries on there, with whoever that thread talks to. */
    private suspend fun opened() {
        val id = threadId ?: return
        if (talked.values.any { it.id == id }) return
        val chat = Chats.get(connection, id)
        if (chat.agentId.isNotEmpty() && chat.agentId != target.agentId) {
            val name = runCatching { Agents.list(connection).firstOrNull { it.id == chat.agentId }?.name }.getOrNull().orEmpty()
            choose(Target(chat.model, chat.agentId, name))
        } else if (chat.agentId.isEmpty() && target.isAgent) {
            choose(Target(chat.model))
        }
        talked[key(target)] = chat
        thread = chat
    }

    /** Listens straight away; speech to text and the voice load meanwhile, if they aren't loaded already. */
    private suspend fun converse() = coroutineScope {
        // The microphone runs for the whole talk; frames wait here while the reply is worked on.
        val mic = listening(MediaRecorder.AudioSource.VOICE_COMMUNICATION) { muted }
        val detector = VoiceDetector(VoiceModels.folder(context, Stage.VAD), settings.pauseMs)
        val engines = Engines.get(context, settings)
        val mine = if (settings.onlyMyVoice) VoicePrint.load(context) else null
        val prints = mine?.let { VoicePrint.Maker(VoiceModels.folder(context, Stage.SPEAKER)) }
        fun overTalk() = if (settings.talkOver) OverTalk(detector, settings.ignoreBackground, mine, prints) else null
        try {
            var fresh = begin(mic, engines, overTalk()) != Ending.VOICE
            while (true) {
                phase = Phase.LISTENING
                val speech = listen(mic, detector, fresh) ?: break
                model = Doing.Hearing
                phase = Phase.THINKING
                heard = engines.hearing.await().text(speech)
                fresh = true
                if (heard.isBlank()) continue // a cough or a door: keep listening
                val ending = answer(heard, mic, engines, overTalk())
                // Something that waits on a spoken answer keeps the talk listening.
                if (ending == Ending.GOODBYE || (ending == Ending.FULL && !settings.keepGoing && asks.none { it.open && !it.web })) break
                fresh = ending != Ending.VOICE // talked over: their words are already being heard
            }
        } finally {
            withContext(NonCancellable) {
                mic.cancel()
                detector.close()
                prints?.close()
                Engines.idle(keep = settings.alwaysListen)
            }
        }
    }

    /**
     * Reads the chat's last answer aloud, for a talk that [speaksFirst]; the person stops it as they stop
     * a reply. A chat that an automation started has no instructions yet for being spoken with, so it gets Talk's.
     */
    private suspend fun begin(mic: ReceiveChannel<FloatArray>, engines: Engines.Loaded, overTalk: OverTalk?): Ending = coroutineScope {
        val chat = thread?.takeIf { speaksFirst && !begun } ?: return@coroutineScope Ending.FULL
        begun = true
        phase = Phase.ANSWERING
        model = Doing.Thinking
        val answer = Chats.lines(connection, chat.id).lastOrNull { it.role == "assistant" }?.text.orEmpty()
        reply = visible(answer)
        model = null
        if (chat.automated) launch { val _ = runCatching { prepare(chat) } }
        voice = Doing.Voicing.takeIf { settings.readAloud } // it may still have to load
        val speaker = speaker(engines).also { if (it == null) voice = null }
        untilStopped(speaker, mic, overTalk) {
            speaker?.let { voice -> launch { say(voice, answer, ReadAloud::pieces) }.also { speaking = it }.run { join(); begunAloud = !isCancelled } }
            waiting(chat, speaker)
        }
    }

    /** Sets [chat] to Talk's instructions, unless it has its own. */
    private suspend fun prepare(chat: Chat) {
        val now = Chats.settings(connection, chat.id)
        if (now.systemPrompt.isBlank()) Chats.saveSettings(connection, chat.id, now.copy(systemPrompt = settings.prompt.systemPrompt))
    }

    /** [hear] what is said next; a [fresh] listen forgets what the microphone heard meanwhile. */
    private suspend fun listen(mic: ReceiveChannel<FloatArray>, detector: VoiceDetector, fresh: Boolean): FloatArray? {
        if (fresh) {
            while (mic.tryReceive().isSuccess) continue
            detector.reset()
        }
        while (true) {
            hear(mic, detector, WAIT_MS) { level = (loudness(it) * 6).coerceAtMost(1f) }?.let { return it }
            if (!muted) return null
        }
    }

    /**
     * Sends [text], shows the reply as it is written, and reads each piece of it aloud as soon as the
     * model finishes it (at a tool call, at the end of a turn), through every turn of the reply. Then
     * it reads out what the thread waits on the person for. When [text] answers one of those (a yes or
     * no, or the answer to a question), it is answered instead of sent, and what follows is read. The
     * reply stops when [overTalk] hears the person, or on a tap.
     */
    private suspend fun answer(text: String, mic: ReceiveChannel<FloatArray>, engines: Engines.Loaded, overTalk: OverTalk?): Ending {
        reply = ""
        problem = null
        note = null
        askedAt = SystemClock.elapsedRealtime()
        model = Doing.Thinking
        val (chat, isNew) = threadFor(target)
        val settles = settling(text)
        phase = Phase.ANSWERING
        val speaker = speaker(engines)
        val ending = untilEnded(chat) {
            untilStopped(speaker, mic, overTalk) {
                if (settles == null) follow(Reply.to(connection, chat.id, text, pictures.also { pictures = emptyList() }), speaker)
                else {
                    settles()
                    follow(Reply.after(connection, chat.id), speaker, said = tr("Okay."))
                }
                waiting(chat, speaker)
            }.let { if (it == Ending.FULL && Spoken.ends(reply)) Ending.GOODBYE else it }
        }
        if (ending != Ending.FULL) { val _ = runCatching { Chats.stop(connection, chat.id) } }
        if (ending == Ending.VOICE) note = tr("Stopped: it heard you talk.")
        // Closing by itself suits a goodbye that was heard; one only shown (or not read) stays to be read.
        if (ending == Ending.GOODBYE) saidGoodbye = speaker != null && problem == null
        if (live == null) threads.remember(target, chat)
        if (isNew) name(chat)
        return ending
    }

    /** Runs [reading], which shows something and reads it with [speaker], until it is done or the person stops it: [overTalk] hears them, or they tap. */
    private suspend fun untilStopped(speaker: Voice?, mic: ReceiveChannel<FloatArray>, overTalk: OverTalk?, reading: suspend CoroutineScope.() -> Unit): Ending = coroutineScope {
        while (taps.tryReceive().isSuccess) continue // a tap before this doesn't stop it
        val stopped = CompletableDeferred<Ending>()
        ticking = if (settings.thinkingSound && speaker != null) launch { tickWhileWaiting() } else null
        val jobs = listOfNotNull(
            ticking,
            launch { coroutineScope(reading); stopped.complete(Ending.FULL) },
            overTalk?.takeIf { speaker != null }?.let { launch { while (!it.heard(mic.receive())) continue; stopped.complete(Ending.VOICE) } },
            if (settings.tapToInterrupt) launch { taps.receive(); stopped.complete(Ending.TAP) } else null,
        )
        stopped.await().also { jobs.forEach(Job::cancel) }
    }

    /**
     * How [heard] answers the first thing the thread waits on that a voice may answer: the words of a
     * question, or a plain yes ("yes", "approve") or no ("no", "reject"). Null when it answers nothing,
     * and is a message.
     */
    private fun settling(heard: String): (suspend () -> Unit)? {
        if (isLocked(context)) return null
        val ask = asks.firstOrNull { it.open && !it.web && (it.reply != null || it.voice) } ?: return null
        ask.reply?.let { call -> return { connection.answer(call, heard); settled(ask) } }
        val yes = saysYes(heard) ?: return null
        val call = (if (yes) ask.yes else ask.no) ?: return null
        return { connection.answer(call); settled(ask, yes) }
    }

    /** Answers [ask] with yes or no, from a tap on the talk sheet. */
    fun decide(ask: Ask, yes: Boolean) = (if (yes) ask.yes else ask.no)?.let { call -> settle(ask, yes) { connection.answer(call) } }

    /** Answers [ask], a question, with typed [words]. */
    fun decide(ask: Ask, words: String) = ask.reply?.let { call -> settle(ask) { connection.answer(call, words) } }

    /** [ask] no longer waits; a tap and a voice may say so at the same time. An automation it said [yes] to calls back, when the person chose that. */
    @Synchronized private fun settled(ask: Ask, yes: Boolean = false) {
        asks = asks - ask
        if (yes && settings.callBack) ask.automation?.let { store.saveCaller(TalkStore.server(settings), it, may = true) }
    }

    private fun settle(ask: Ask, yes: Boolean = false, call: suspend () -> Unit) = scope.launch(Dispatchers.IO) {
        runCatching { check(!isLocked(context)) { UNLOCK }; call() }
            .onSuccess { settled(ask, yes) }
            .onFailure { problem = Errors.describe(it, settings.advanced) }
    }

    /**
     * Shows the reply's [parts] as they come (without their thinking), and reads each piece aloud
     * once it ends, in order, while the next is written. [said] is read when the reply has no words.
     */
    private suspend fun follow(parts: Flow<ReplyPart>, voice: Voice?, said: String? = null) = coroutineScope {
        val pieces = Channel<String>(Channel.UNLIMITED)
        val reading = voice?.let { launch { for (piece in pieces) say(it, piece) } }
        speaking = reading
        var written = ""
        var piece = ""
        parts.collect { part ->
            when (part) {
                is ReplyPart.Words -> {
                    written += part.text
                    piece += part.text
                    visible(written).let {
                        if (it != reply) model = Doing.Writing // words of thinking, which don't show, leave it thinking
                        reply = it
                    }
                }
                ReplyPart.PieceEnd -> {
                    pieces.trySend(piece)
                    piece = ""
                    if (written.isNotBlank() && !written.endsWith("\n\n")) written += "\n\n" // each piece a paragraph of its own
                }
                is ReplyPart.Now -> model = part.doing
            }
        }
        pieces.trySend(piece.ifBlank { said.takeIf { written.isBlank() }.orEmpty() })
        pieces.close()
        reading?.join()
    }

    /** Ticks softly every now and then for as long as the person can only wait. A tick that can't be played is not worth an error. */
    private suspend fun tickWhileWaiting() {
        while (true) {
            delay(TICK_MS)
            if (doing?.waits == true) { val _ = runCatching { play(tick) } }
        }
    }

    /** Reads out what the thread waits on the person for, and keeps it to answer by voice or tap. On a locked phone it only says that something waits. */
    private suspend fun waiting(chat: Chat, voice: Voice?) {
        try {
            asks = connection.asks(chat.id, Chats.lines(connection, chat.id), Standing.look(connection, chat.id)).filter(Ask::open)
        } catch (failure: IOException) {
            problem = tr("What waits for your answer couldn't be read: {}", Errors.describe(failure, settings.advanced))
        }
        if (asks.isNotEmpty() && isLocked(context)) {
            asks = emptyList()
            note = UNLOCK
            voice?.let { say(it, UNLOCK) }
        }
        voice?.let { asks.forEach { ask -> say(voice, ask.spoken) } }
    }

    /** [text] without its thinking, as shown. */
    private fun visible(text: String) = Thinking.split(text, settings.thinkTags).filterNot { it.thinking }.joinToString("\n\n") { it.text.trim() }.trim()

    /** Reads [text] aloud (its thinking, Markdown and the end marker left out), [cut] into pieces of which the next is made while one is heard. If the voice fails, the text stays and says why. */
    private suspend fun say(voice: Voice, text: String, cut: (String) -> List<String> = ::listOf) {
        val words = Spoken.text(visible(text)).ifEmpty { return }
        try {
            this.voice = Doing.Voicing
            cut(words).asFlow().map(voice::speech).buffer(1).collect {
                this.voice = Doing.Reading
                play(it)
            }
        } catch (failure: CancellationException) {
            throw failure
        } catch (failure: Exception) {
            problem = tr("The reply couldn't be read aloud: {}", Errors.describe(failure, settings.advanced))
        } finally {
            this.voice = null
        }
    }

    /** Runs [reply] (the reply to a message in [chat]); a talk that ends meanwhile stops that reply on the server too. */
    private suspend fun untilEnded(chat: Chat, reply: suspend CoroutineScope.() -> Ending): Ending = try {
        coroutineScope(reply)
    } catch (ended: CancellationException) {
        withContext(NonCancellable) { runCatching { Chats.stop(connection, chat.id) } }
        throw ended
    }

    /** The voice replies are read with; when it can't be loaded, replies come as text and say why. */
    private suspend fun speaker(engines: Engines.Loaded): Voice? = try {
        engines.speaking.await()
    } catch (failure: CancellationException) {
        throw failure
    } catch (failure: Exception) {
        problem = tr("Replies can't be read aloud: {}", Errors.describe(failure, settings.advanced))
        null
    }

    /**
     * The thread for [target], and whether it is new: the one this talk already used with it, the last
     * one while recent, or a new one. The models share a thread, switched to the model that answers;
     * with none picked, the server's first model answers.
     */
    private suspend fun threadFor(target: Target): Pair<Chat, Boolean> {
        val known = talked[key(target)] ?: threads.recent(target).takeUnless { isLocked(context) }
        val model = target.model.ifBlank { known?.model?.ifBlank { null } ?: connection.models().firstOrNull() ?: error(tr("Talk's server has no models yet")) }
        val current = known ?: threads.create(target, model)
        val switched = if (!target.isAgent && current.model != model) {
            Chats.switchModel(connection, current.id, model)
            current.copy(model = model)
        } else current
        talked[key(target)] = switched
        thread = switched
        return switched to (known == null)
    }

    private fun key(target: Target) = target.agentId

    /** Names a new thread after what the talk is about; a title is a nicety, never worth an error. */
    private fun name(chat: Chat) = scope.launch {
        val _ = runCatching { Titles.name(connection, chat.id, chat.title, chat.model, Chats.lines(connection, chat.id)) }
    }
}
