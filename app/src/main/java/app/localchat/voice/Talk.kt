package app.localchat.voice

import android.content.Context
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaRecorder
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.localchat.Chat
import app.localchat.Chats
import app.localchat.Errors
import app.localchat.Settings
import app.localchat.Thinking
import app.localchat.Titles
import kotlinx.coroutines.CancellationException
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

/**
 * One spoken conversation: listen until a pause, turn the speech into text, send it to a chat on the
 * server, show and speak the reply, and (when set) listen again. Speaking over a reply stops it. The
 * conversation is saved on the server as an ordinary chat; the phone keeps none of it.
 */
class Talk(private val context: Context, private val scope: CoroutineScope, val continuing: Chat? = null) {
    enum class Phase { STARTING, LISTENING, THINKING, ANSWERING, DONE }

    private val settings = Settings(context)
    private val config = settings.load()
    private val voice = settings.loadVoice()
    private val tags = settings.loadThinkTags()

    val model get() = continuing?.model?.ifBlank { null } ?: config.model
    var phase by mutableStateOf(Phase.STARTING); private set
    var heard by mutableStateOf(""); private set
    var reply by mutableStateOf(""); private set
    var problem by mutableStateOf<String?>(null); private set

    /** The chat this talk is saved in: the one it [continuing], or a new one once it has said something. */
    var chat by mutableStateOf(continuing); private set

    private var job: Job? = null
    private var speaking: Job? = null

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

    private suspend fun converse() = coroutineScope {
        // The microphone runs for the whole talk; frames wait here while the reply is worked on.
        val mic = Channel<FloatArray>(capacity = 300, onBufferOverflow = BufferOverflow.DROP_OLDEST)
        val feed = launch { microphone(MediaRecorder.AudioSource.VOICE_COMMUNICATION).collect { mic.trySend(it) } }
        val detector = VoiceDetector(VoiceModels.folder(context, Stage.VAD), voice.pauseMs)
        val transcriber = Speech.transcriber(context, config, voice)
        val speaker = if (voice.readAloud) Speech.voice(context, config, voice) else null
        try {
            var fresh = true
            while (true) {
                phase = Phase.LISTENING
                val speech = listen(mic, detector, fresh) ?: break
                phase = Phase.THINKING
                heard = transcriber.text(speech)
                fresh = true
                if (heard.isBlank()) continue // a cough or a door: keep listening
                reply = ""
                val interrupted = answer(heard, mic, detector, speaker)
                if (!interrupted && !voice.keepGoing) break
                fresh = !interrupted
            }
        } finally {
            withContext(NonCancellable) {
                feed.cancel()
                detector.close()
                transcriber.close()
                speaker?.close()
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
     * Sends [text] and shows the reply as it comes, speaking each sentence once it is whole. Returns
     * true when the person spoke over it: the reply is stopped and their words are already being heard.
     */
    private suspend fun answer(text: String, mic: ReceiveChannel<FloatArray>, detector: VoiceDetector, speaker: Voice?): Boolean {
        val first = chat == null
        val chat = chat ?: Chats.create(config).also { chat = it }
        phase = Phase.ANSWERING
        var interrupted = false
        coroutineScope {
            val sentences = Channel<String>(Channel.UNLIMITED)
            val replying = launch {
                speaking = speaker?.let { voice -> launch { for (sentence in sentences) play(voice.speech(sentence)) } }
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
            if (speaker != null) {
                val overTalk = launch {
                    detector.reset()
                    while (!detector.speaking) detector.utterance(mic.receive())
                    interrupted = true
                    replying.cancel()
                }
                replying.join()
                overTalk.cancel()
            }
        }
        if (interrupted) runCatching { Chats.stop(config, chat.id) }
        if (first) name(chat)
        return interrupted
    }

    /** Names a new chat after what the talk is about, as the chat screen does; a title is a nicety, never worth an error. */
    private fun name(chat: Chat) = scope.launch {
        runCatching {
            Titles.suggest(config, model, Chats.lines(config, chat.id)).takeIf(String::isNotEmpty)?.let { Chats.rename(config, chat.id, it) }
        }
    }
}
