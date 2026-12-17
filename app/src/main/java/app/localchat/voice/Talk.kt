package app.localchat.voice

import android.content.Context
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaRecorder
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.localchat.Agents
import app.localchat.Chat
import app.localchat.Chats
import app.localchat.Errors
import app.localchat.Models
import app.localchat.Settings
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
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** How long to wait for someone to start speaking. */
const val WAIT_MS = 8_000L

/** Who answers a talk: a saved agent (by [agentId], called [agentName]), or else [model] ("" for the app's model). */
data class Target(val model: String, val agentId: String = "", val agentName: String = "") {
    val isAgent get() = agentId.isNotEmpty()
    val label get() = agentName.ifBlank { model }

    companion object {
        fun of(voice: VoiceSettings, appModel: String) = Target(voice.talkModel.ifBlank { appModel }, voice.talkAgent, voice.talkAgentName)
    }
}

/**
 * One spoken conversation: listen until a pause, turn the speech into text, send it to a chat on the
 * server, show the reply as it is written, read it aloud in one go once it is complete, and (when set)
 * listen again. The person stops a reply by talking over it or tapping, as they chose. Whoever they
 * talked with last answers. A talk started in the app [continuing] a chat carries on there when that
 * chat can be answered by them; otherwise talks go to the Voice project, carrying on in the last
 * talk's chat while it is recent. Nothing of the conversation is kept on the phone.
 */
class Talk(private val context: Context, private val scope: CoroutineScope, val continuing: Chat? = null) {
    enum class Phase { STARTING, LISTENING, THINKING, ANSWERING, DONE }

    /** How a reply ended: in full, in full with the model ending the talk (a goodbye), or stopped by the person's voice or a tap. */
    private enum class Ending { FULL, GOODBYE, VOICE, TAP }

    private val settings = Settings(context)
    private val config = settings.load()
    private val voice = settings.loadVoice()
    private val tags = settings.loadThinkTags()

    /** Who answers: whoever the person talked with last; "same as your chats" is the open chat's model, or else the app's. */
    var target by mutableStateOf(Target.of(voice, continuing?.model?.ifBlank { null } ?: config.model)); private set
    var phase by mutableStateOf(Phase.STARTING); private set
    var heard by mutableStateOf(""); private set
    var reply by mutableStateOf(""); private set
    var problem by mutableStateOf<String?>(null); private set

    /** Why the last reply stopped before its end, when the person may not know (it heard a voice). */
    var note by mutableStateOf<String?>(null); private set

    /** The model said goodbye and it was read aloud: the talk is over, and its window closes by itself. */
    var saidGoodbye by mutableStateOf(false); private set

    /** The chat this talk is saved in, once known. */
    var chat by mutableStateOf(continuing?.takeIf { fits(it, target) }); private set

    /** This talk's chats, per who answers, so switching back returns to the same one. */
    private val chats = mutableMapOf<String, Chat>()

    /** Whether a tap on the talk window, or talking over the reply, stops it. */
    val tapToInterrupt get() = voice.tapToInterrupt
    val talkOver get() = voice.talkOver

    private var job: Job? = null
    private var speaking: Job? = null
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

    /** Ends the talk; what was said so far stays in the chat, and a reply being written is stopped on the server too. */
    fun stop() {
        job?.cancel()
        phase = Phase.DONE
    }

    /** Stops reading this reply aloud; the text keeps coming. */
    fun quiet() {
        speaking?.cancel()
    }

    /** Stops the reply (text and voice) and listens again: a tap on the talk window. */
    fun interrupt() {
        taps.trySend(Unit)
    }

    /** Answers from [next] on, and from now on in other talks too. */
    fun choose(next: Target) {
        target = next
        settings.saveVoice(settings.loadVoice().copy(talkModel = if (next.isAgent) "" else next.model, talkAgent = next.agentId, talkAgentName = next.agentName))
    }

    /** Who can answer: the person's saved agents, then the server's models. */
    suspend fun targets(): List<Target> = withContext(Dispatchers.IO) {
        runCatching { Agents.list(config).map { Target(it.model, it.id, it.name) } }.getOrDefault(emptyList()) + Models.installed(config).map { Target(it) }
    }

    private suspend fun run() = Mic.use {
        val audio = context.getSystemService(AudioManager::class.java)
        val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK).setAudioAttributes(assistantAudio).build()
        try {
            audio.requestAudioFocus(focus)
            converse()
        } catch (failure: CancellationException) {
            throw failure
        } catch (failure: Exception) {
            problem = Errors.plain(failure)
        } finally {
            audio.abandonAudioFocusRequest(focus)
            phase = Phase.DONE
        }
    }

    /** Listens straight away; speech to text and the voice load meanwhile, if they aren't loaded already. */
    private suspend fun converse() = coroutineScope {
        // The microphone runs for the whole talk; frames wait here while the reply is worked on.
        val mic = Channel<FloatArray>(capacity = 300, onBufferOverflow = BufferOverflow.DROP_OLDEST)
        val feed = launch { microphone(MediaRecorder.AudioSource.VOICE_COMMUNICATION).collect { mic.trySend(it) } }
        val detector = VoiceDetector(VoiceModels.folder(context, Stage.VAD), voice.pauseMs)
        val engines = Engines.get(context, config, voice)
        val mine = if (voice.onlyMyVoice) VoicePrint.load(context) else null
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
                val overTalk = if (voice.talkOver) OverTalk(detector, voice.ignoreBackground, mine, prints) else null
                val ending = answer(heard, mic, engines, overTalk)
                if (ending == Ending.GOODBYE || (ending == Ending.FULL && !voice.keepGoing)) break
                fresh = ending != Ending.VOICE // talked over: their words are already being heard
            }
        } finally {
            withContext(NonCancellable) {
                feed.cancel()
                detector.close()
                prints?.close()
                Engines.idle(keep = voice.alwaysListen)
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
     * Sends [text], shows the reply as it is written, and then reads all of it aloud in one go. The
     * reply stops when [overTalk] hears the person, or on a tap.
     */
    private suspend fun answer(text: String, mic: ReceiveChannel<FloatArray>, engines: Engines.Loaded, overTalk: OverTalk?): Ending {
        reply = ""
        problem = null
        note = null
        val (chat, isNew) = chatFor(target)
        phase = Phase.ANSWERING
        val speaker = speaker(engines)
        while (taps.tryReceive().isSuccess) continue // a tap before this reply doesn't stop it
        val ending = untilEnded(chat) {
            val stopped = CompletableDeferred<Ending>()
            val jobs = listOfNotNull(
                launch {
                    write(chat, text)
                    speaker?.let { readAloud(it) }
                    stopped.complete(if (Spoken.ends(reply)) Ending.GOODBYE else Ending.FULL)
                },
                overTalk?.takeIf { speaker != null }?.let { launch { while (!it.heard(mic.receive())) continue; stopped.complete(Ending.VOICE) } },
                if (voice.tapToInterrupt) launch { taps.receive(); stopped.complete(Ending.TAP) } else null,
            )
            stopped.await().also { jobs.forEach(Job::cancel) }
        }
        if (ending != Ending.FULL) runCatching { Chats.stop(config, chat.id) }
        if (ending == Ending.VOICE) note = "Stopped: it heard you talk."
        // Closing by itself suits a goodbye that was heard; one only shown (or not read) stays to be read.
        if (ending == Ending.GOODBYE) saidGoodbye = speaker != null && problem == null
        if (chat.id != continuing?.id) TalkChats.remember(context, target, chat)
        if (isNew) name(chat)
        return ending
    }

    /** Runs [reply] (the reply to a message in [chat]); a talk that ends meanwhile stops that reply on the server too. */
    private suspend fun untilEnded(chat: Chat, reply: suspend CoroutineScope.() -> Ending): Ending = try {
        coroutineScope(reply)
    } catch (ended: CancellationException) {
        withContext(NonCancellable) { runCatching { Chats.stop(config, chat.id) } }
        throw ended
    }

    /** The voice replies are read with; when it can't be loaded, replies come as text and say why. */
    private suspend fun speaker(engines: Engines.Loaded): Voice? = try {
        engines.speaking.await()
    } catch (failure: CancellationException) {
        throw failure
    } catch (failure: Exception) {
        problem = "Replies can't be read aloud: " + Errors.plain(failure)
        null
    }

    /** Shows the reply to [text] in [chat] as it is written, without its thinking. */
    private suspend fun write(chat: Chat, text: String) {
        var written = ""
        Chats.answer(config, chat.id, text).collect { words ->
            written += words
            reply = Thinking.split(written, tags).filterNot { it.thinking }.joinToString("\n\n") { it.text }
        }
    }

    /** Reads the whole reply aloud as one piece, until it ends or [quiet] stops it. If the voice fails, the reply stays as text and says why. */
    private suspend fun readAloud(voice: Voice) = coroutineScope {
        val words = Spoken.text(reply).ifEmpty { return@coroutineScope }
        speaking = launch {
            try {
                play(voice.speech(words))
            } catch (failure: CancellationException) {
                throw failure
            } catch (failure: Exception) {
                problem = "The reply couldn't be read aloud: " + Errors.plain(failure)
            }
        }
    }

    /**
     * The chat for [target], and whether it is new. A talk in an existing chat stays there while that
     * chat [fits] who answers. Otherwise each agent, and the models together, have their own chat: the
     * one this talk already used, the last talk's while recent, or a new one. A model chat is switched
     * to the model that answers.
     */
    private suspend fun chatFor(target: Target): Pair<Chat, Boolean> {
        val key = target.agentId
        val here = continuing?.takeIf { fits(it, target) }
        val known = here ?: chats[key] ?: TalkChats.recent(context, config, target, voice.continueMinutes)
        val current = known ?: TalkChats.create(config, target, voice.voiceProject, voice.instructions)
        val switched = if (!target.isAgent && current.agentId.isEmpty() && target.model.isNotEmpty() && current.model != target.model) {
            Chats.switchModel(config, current.id, target.model)
            current.copy(model = target.model)
        } else current
        chat = switched
        if (here == null) chats[key] = switched
        return switched to (known == null)
    }

    /**
     * Whether the talk can go on in [chat], the one open in the app: an agent only in its own chat (a
     * chat's agent can't change), a model only in a chat it already answers, so a talk never moves the
     * app's chat to another model.
     */
    private fun fits(chat: Chat, target: Target) = chat.agentId == target.agentId && (target.isAgent || target.model.isEmpty() || chat.model == target.model)

    /** Names a new chat after what the talk is about, as the chat screen does; a title is a nicety, never worth an error. */
    private fun name(chat: Chat) = scope.launch {
        runCatching { Titles.name(config, chat.id, chat.title, chat.model.ifBlank { config.model }, Chats.lines(config, chat.id)) }
    }
}
