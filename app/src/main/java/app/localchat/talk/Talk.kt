package app.localchat.talk

import android.content.Context
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaRecorder
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.localchat.Agents
import app.localchat.ServerConfig
import app.localchat.Chat
import app.localchat.Chats
import app.localchat.Errors
import app.localchat.Models
import app.localchat.Thinking
import app.localchat.Titles
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.channels.SendChannel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** How long to wait for someone to start speaking. */
const val WAIT_MS = 8_000L

/**
 * One spoken conversation with the Talk assistant, on Talk's own server and settings only: listen
 * until a pause, turn the speech into text, send it to a talk thread, show the reply as it is written,
 * read each piece aloud once it is done (what comes before a tool call while the tool runs), and (when
 * set) listen again. The person stops a reply
 * by talking over it or tapping, as they chose. Whoever they talked with last answers. A talk opened
 * on a thread ([threadId]) carries on there; otherwise it carries on in the last thread with whoever
 * answers while that is recent, or starts a new one. Nothing of the conversation is kept on the phone.
 */
class Talk(private val context: Context, private val scope: CoroutineScope, private val threadId: String? = null) {
    enum class Phase { STARTING, LISTENING, THINKING, ANSWERING, DONE }

    /** How a reply ended: in full, in full with the model ending the talk (a goodbye), or stopped by the person's voice or a tap. */
    private enum class Ending { FULL, GOODBYE, VOICE, TAP }

    private val store = TalkStore.of(context)
    private val settings = store.load()
    private val connection: ServerConfig = settings.connection
    private val threads = TalkThreads(store, settings)

    var target by mutableStateOf(settings.target); private set
    var phase by mutableStateOf(Phase.STARTING); private set
    var heard by mutableStateOf(""); private set
    var reply by mutableStateOf(""); private set
    var problem by mutableStateOf<String?>(null); private set

    /** Why the last reply stopped before its end, when the person may not know (it heard a voice). */
    var note by mutableStateOf<String?>(null); private set

    /** The model said goodbye and it was read aloud: the talk is over, and its window closes by itself. */
    var saidGoodbye by mutableStateOf(false); private set

    /** The thread this talk is in, once known. */
    var thread by mutableStateOf<Chat?>(null); private set

    /** This talk's threads, per who answers, so switching back returns to the same one. */
    private val talked = mutableMapOf<String, Chat>()

    /** Whether a tap on the talk window, or talking over the reply, stops it. */
    val tapToInterrupt get() = settings.tapToInterrupt
    val talkOver get() = settings.talkOver

    private var job: Job? = null
    private var speaking: Job? = null

    /** The person asked for quiet, or the voice failed: the rest of this reply is only shown. */
    @Volatile private var hushed = false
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
            phase = Phase.STARTING
            run()
        }
    }

    /** Ends the talk; what was said so far stays in the thread, and a reply being written is stopped on the server too. */
    fun stop() {
        job?.cancel()
        phase = Phase.DONE
    }

    /** Stops reading this reply aloud, the rest of it too; the text keeps coming. */
    fun quiet() {
        hushed = true
        speaking?.cancel()
    }

    /** Stops the reply (text and voice) and listens again: a tap on the talk window. */
    fun interrupt() {
        taps.trySend(Unit)
    }

    /** Answers from [next] on, and from now on in other talks too. */
    fun choose(next: Target) {
        target = next
        store.update { it.answeredBy(next) }
    }

    /** Who can answer: the saved agents on Talk's server, then its models. */
    suspend fun targets(): List<Target> = withContext(Dispatchers.IO) {
        runCatching { Agents.list(connection).map { Target(it.model, it.id, it.name) } }.getOrDefault(emptyList()) + Models.installed(connection).map { Target(it) }
    }

    private suspend fun run() = Mic.use {
        val audio = context.getSystemService(AudioManager::class.java)
        val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK).setAudioAttributes(assistantAudio).build()
        try {
            check(connection.baseUrl.isNotBlank()) { "Set up Talk's server first, in Settings › Talk assistant." }
            audio.requestAudioFocus(focus)
            opened()
            converse()
        } catch (failure: CancellationException) {
            throw failure
        } catch (failure: Exception) {
            problem = Errors.describe(failure, settings.advanced)
        } finally {
            audio.abandonAudioFocusRequest(focus)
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
        val mic = Channel<FloatArray>(capacity = 300, onBufferOverflow = BufferOverflow.DROP_OLDEST)
        val feed = launch { microphone(MediaRecorder.AudioSource.VOICE_COMMUNICATION).collect { mic.trySend(it) } }
        val detector = VoiceDetector(VoiceModels.folder(context, Stage.VAD), settings.pauseMs)
        val engines = Engines.get(context, settings)
        val mine = if (settings.onlyMyVoice) VoicePrint.load(context) else null
        val prints = mine?.let { VoicePrint.Maker(VoiceModels.folder(context, Stage.SPEAKER)) }
        try {
            var fresh = true
            while (true) {
                phase = Phase.LISTENING
                val speech = listen(mic, detector, fresh) ?: break
                phase = Phase.THINKING
                heard = engines.hearing.await().text(speech)
                fresh = true
                if (heard.isBlank()) continue // a cough or a door: keep listening
                val overTalk = if (settings.talkOver) OverTalk(detector, settings.ignoreBackground, mine, prints) else null
                val ending = answer(heard, mic, engines, overTalk)
                if (ending == Ending.GOODBYE || (ending == Ending.FULL && !settings.keepGoing)) break
                fresh = ending != Ending.VOICE // talked over: their words are already being heard
            }
        } finally {
            withContext(NonCancellable) {
                feed.cancel()
                detector.close()
                prints?.close()
                Engines.idle(keep = settings.alwaysListen)
            }
        }
    }

    /** [hear] what is said next; a [fresh] listen forgets what the microphone heard meanwhile. */
    private suspend fun listen(mic: ReceiveChannel<FloatArray>, detector: VoiceDetector, fresh: Boolean): FloatArray? {
        if (fresh) {
            while (mic.tryReceive().isSuccess) continue
            detector.reset()
        }
        return hear(mic, detector, WAIT_MS)
    }

    /**
     * Sends [text] and shows the reply as it is written, reading each piece of it aloud once the
     * piece is done (see [ReplyPart]): what the model says before a tool call is heard while the tool
     * runs. The reply stops when [overTalk] hears the person, or on a tap.
     */
    private suspend fun answer(text: String, mic: ReceiveChannel<FloatArray>, engines: Engines.Loaded, overTalk: OverTalk?): Ending {
        reply = ""
        problem = null
        note = null
        hushed = false
        val (chat, isNew) = threadFor(target)
        phase = Phase.ANSWERING
        val speaker = speaker(engines)
        while (taps.tryReceive().isSuccess) continue // a tap before this reply doesn't stop it
        val ending = untilEnded(chat) {
            val stopped = CompletableDeferred<Ending>()
            val pieces = Channel<String>(Channel.UNLIMITED)
            val jobs = listOfNotNull(
                launch {
                    try {
                        write(chat, text, pieces)
                    } finally {
                        pieces.close()
                    }
                },
                launch {
                    for (piece in pieces) speaker?.let { readAloud(it, piece) }
                    stopped.complete(if (Spoken.ends(reply)) Ending.GOODBYE else Ending.FULL)
                },
                overTalk?.takeIf { speaker != null }?.let { launch { while (!it.heard(mic.receive())) continue; stopped.complete(Ending.VOICE) } },
                if (settings.tapToInterrupt) launch { taps.receive(); stopped.complete(Ending.TAP) } else null,
            )
            stopped.await().also { jobs.forEach(Job::cancel) }
        }
        if (ending != Ending.FULL) runCatching { Chats.stop(connection, chat.id) }
        if (ending == Ending.VOICE) note = "Stopped: it heard you talk."
        // Closing by itself suits a goodbye that was heard; one only shown (or not read) stays to be read.
        if (ending == Ending.GOODBYE) saidGoodbye = speaker != null && problem == null
        threads.remember(target, chat)
        if (isNew) name(chat)
        return ending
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
        problem = "Replies can't be read aloud: " + Errors.describe(failure, settings.advanced)
        null
    }

    /**
     * Shows the reply to [text] in [chat] as it is written, without its thinking, and hands each
     * finished piece to [pieces]. Pieces show as paragraphs of their own, so their words never run together.
     */
    private suspend fun write(chat: Chat, text: String, pieces: SendChannel<String>) {
        val done = mutableListOf<String>()
        var writing = ""
        fun shown(piece: String) = Thinking.split(piece, settings.thinkTags).filterNot { it.thinking }.joinToString("\n\n") { it.text.trim() }.trim()
        Reply.to(connection, chat.id, text).collect { part ->
            when (part) {
                is ReplyPart.Words -> writing += part.text
                ReplyPart.PieceEnd -> {
                    shown(writing).takeIf(String::isNotEmpty)?.let { done += it; pieces.send(it) }
                    writing = ""
                }
            }
            reply = (done + shown(writing)).filter(String::isNotEmpty).joinToString("\n\n")
        }
        // A reply cut off before its end (the stream gave up) is still heard as far as it got.
        shown(writing).takeIf(String::isNotEmpty)?.let { pieces.send(it) }
    }

    /** Reads one [piece] of the reply aloud, until it ends or [quiet] stops it; after [quiet] or a voice failure the rest stays text. */
    private suspend fun readAloud(voice: Voice, piece: String) = coroutineScope {
        val words = Spoken.text(piece).ifEmpty { return@coroutineScope }
        if (hushed) return@coroutineScope
        speaking = launch {
            try {
                play(voice.speech(words))
            } catch (failure: CancellationException) {
                throw failure
            } catch (failure: Exception) {
                hushed = true
                problem = "The reply couldn't be read aloud: " + Errors.describe(failure, settings.advanced)
            }
        }
    }

    /**
     * The thread for [target], and whether it is new: the one this talk already used with it, the last
     * one while recent, or a new one. The models share a thread, switched to the model that answers;
     * with none picked, the server's first model answers.
     */
    private suspend fun threadFor(target: Target): Pair<Chat, Boolean> {
        val known = talked[key(target)] ?: threads.recent(target)
        val model = target.model.ifBlank { known?.model?.ifBlank { null } ?: Models.installed(connection).firstOrNull() ?: error("Talk's server has no models yet") }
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
        runCatching { Titles.name(connection, chat.id, chat.title, chat.model, Chats.lines(connection, chat.id)) }
    }
}
