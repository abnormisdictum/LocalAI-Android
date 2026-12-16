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
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** True while a talk has the microphone; always-listening steps aside meanwhile. */
val talkOpen = MutableStateFlow(false)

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
 * server, show and speak the reply, and (when set) listen again. The person stops a reply by talking
 * over it or tapping, as they chose. A talk started in the app [continuing] carries on in that chat;
 * others go to the Voice project, carrying on in the last talk's chat while it is recent. Nothing of
 * the conversation is kept on the phone.
 */
class Talk(private val context: Context, private val scope: CoroutineScope, val continuing: Chat? = null) {
    enum class Phase { STARTING, LISTENING, THINKING, ANSWERING, DONE }

    /** How a reply ended: in full, or stopped by the person's voice or a tap. */
    private enum class Ending { FULL, VOICE, TAP }

    private val settings = Settings(context)
    private val config = settings.load()
    private val voice = settings.loadVoice()
    private val tags = settings.loadThinkTags()

    /** Who answers. A talk in an existing chat starts with that chat's own model. */
    var target by mutableStateOf(continuing?.let { Target(it.model.ifBlank { config.model }) } ?: Target.of(voice, config.model)); private set
    var phase by mutableStateOf(Phase.STARTING); private set
    var heard by mutableStateOf(""); private set
    var reply by mutableStateOf(""); private set
    var problem by mutableStateOf<String?>(null); private set

    /** The chat this talk is saved in, once known. */
    var chat by mutableStateOf(continuing); private set

    /** This talk's chats, per who answers, so switching back returns to the same one. */
    private val chats = mutableMapOf<String, Chat>()

    /** Whether a tap on the talk window, or talking over the reply, stops it. */
    val tapToInterrupt get() = voice.tapToInterrupt
    val talkOver get() = voice.talkOver

    private var job: Job? = null
    private var speaking: Job? = null
    private val taps = Channel<Unit>(Channel.CONFLATED)

    /** Starts listening; also starts a new round once a talk is done. Its work runs off the main thread. */
    fun start() {
        if (job?.isActive == true) return
        heard = ""
        reply = ""
        problem = null
        phase = Phase.STARTING
        job = scope.launch(Dispatchers.Default) { run() }
    }

    /** Ends the talk; what was said so far stays in the chat. */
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

    /** Who can answer: the person's saved agents, then the server's models. A talk inside a chat keeps that chat, so only models can answer there. */
    suspend fun targets(): List<Target> = withContext(Dispatchers.IO) {
        val agents = if (continuing != null) emptyList() else runCatching { Agents.list(config).map { Target(it.model, it.id, it.name) } }.getOrDefault(emptyList())
        agents + Models.installed(config).map { Target(it) }
    }

    private suspend fun run() {
        talkOpen.value = true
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
            talkOpen.value = false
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
                reply = ""
                val overTalk = if (voice.talkOver) OverTalk(detector, voice.ignoreBackground, mine, prints) else null
                val ending = answer(heard, mic, engines.speaking.await(), overTalk)
                if (ending == Ending.FULL && !voice.keepGoing) break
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
     * Sends [text] and shows the reply as it comes. Each whole sentence is made into speech while the
     * one before it plays. The reply stops when [overTalk] hears the person, or on a tap.
     */
    private suspend fun answer(text: String, mic: ReceiveChannel<FloatArray>, speaker: Voice?, overTalk: OverTalk?): Ending {
        val (chat, isNew) = chatFor(target)
        phase = Phase.ANSWERING
        var ending = Ending.FULL
        while (taps.tryReceive().isSuccess) continue // a tap before this reply doesn't stop it
        coroutineScope {
            val sentences = Channel<String>(Channel.UNLIMITED)
            val replying = launch {
                speaking = speaker?.let { voice -> launch { speak(voice, sentences) } }
                var said = 0
                var written = ""
                Chats.answer(config, chat.id, text).collect { words ->
                    written += words
                    reply = Thinking.split(written, tags).filterNot { it.thinking }.joinToString("\n\n") { it.text }
                    val (whole, rest) = Sentences.complete(reply, said)
                    whole.forEach { sentences.send(it) }
                    said = rest
                }
                Sentences.rest(reply, said).takeIf(String::isNotEmpty)?.let { sentences.send(it) }
                sentences.close()
            }
            val stopped = CompletableDeferred<Ending>()
            val watchers = listOfNotNull(
                overTalk?.takeIf { speaker != null }?.let { launch { while (!it.heard(mic.receive())) continue; stopped.complete(Ending.VOICE) } },
                if (voice.tapToInterrupt) launch { taps.receive(); stopped.complete(Ending.TAP) } else null,
                launch { ending = stopped.await(); replying.cancel() },
            )
            replying.join()
            watchers.forEach(Job::cancel)
        }
        if (ending != Ending.FULL) runCatching { Chats.stop(config, chat.id) }
        if (continuing == null) TalkChats.remember(context, target, chat)
        if (isNew) name(chat)
        return ending
    }

    /** Makes each sentence into speech while the one before it plays, so the voice runs without gaps. */
    private suspend fun speak(voice: Voice, sentences: ReceiveChannel<String>) = coroutineScope {
        val sounds = Channel<Pcm>(capacity = 1)
        launch {
            for (sentence in sentences) sounds.send(voice.speech(sentence))
            sounds.close()
        }
        for (sound in sounds) play(sound)
    }

    /**
     * The chat for [target], and whether it is new. A talk in an existing chat stays there. Otherwise
     * each agent, and the models together, have their own chat: the one this talk already used, the
     * last talk's while recent, or a new one. Models share theirs, switched to the model that answers.
     */
    private suspend fun chatFor(target: Target): Pair<Chat, Boolean> {
        val key = target.agentId
        val known = continuing ?: chats[key] ?: TalkChats.recent(context, config, target, voice.continueMinutes)
        val current = known ?: TalkChats.create(config, target, voice.voiceProject)
        val switched = if (!target.isAgent && current.agentId.isEmpty() && target.model.isNotEmpty() && current.model != target.model) {
            Chats.switchModel(config, current.id, target.model)
            current.copy(model = target.model)
        } else current
        chat = switched
        if (continuing == null) chats[key] = switched
        return switched to (known == null)
    }

    /** Names a new chat after what the talk is about, as the chat screen does; a title is a nicety, never worth an error. */
    private fun name(chat: Chat) = scope.launch {
        runCatching {
            Titles.suggest(config, chat.model.ifBlank { config.model }, Chats.lines(config, chat.id)).takeIf(String::isNotEmpty)?.let { Chats.rename(config, chat.id, it) }
        }
    }
}
