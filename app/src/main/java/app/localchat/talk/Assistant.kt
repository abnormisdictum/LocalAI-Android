package app.localchat.talk

import android.Manifest
import android.app.KeyguardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.service.voice.VoiceInteractionService
import android.service.voice.VoiceInteractionSession
import android.service.voice.VoiceInteractionSessionService
import android.speech.RecognitionService
import android.speech.SpeechRecognizer
import app.localchat.core.text
import kotlin.math.log10
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/** Whether the phone is locked now: whoever is near it may not be its owner. */
fun isLocked(context: Context) = context.getSystemService(KeyguardManager::class.java).isKeyguardLocked

/**
 * The app as the phone's assistant. Android starts it once the person picks LocalAI as their
 * digital assistant; the assistant gesture (or the wake phrase) then opens a talk.
 */
class AssistantService : VoiceInteractionService() {
    override fun onReady() {
        super.onReady()
        current = this
        WakeService.sync(this)
    }

    override fun onShutdown() {
        current = null
        super.onShutdown()
    }

    companion object {
        /** The running assistant, while this app is the phone's assistant. */
        @Volatile
        var current: AssistantService? = null
            private set

        fun isDefault(context: Context) = isActiveService(context, ComponentName(context, AssistantService::class.java))

        /** Opens a talk, as the assistant gesture does, or the one [about] a chat of the app; false when the app is not the phone's assistant. */
        fun talk(about: About? = null): Boolean = current?.run { showSession(about?.bundle() ?: Bundle(), 0); true } ?: false
    }
}

/** Gives each assistant request a session, which opens the talk sheet and steps aside. */
class AssistantSessionService : VoiceInteractionSessionService() {
    override fun onNewSession(args: Bundle?): VoiceInteractionSession = object : VoiceInteractionSession(this) {
        override fun onPrepareShow(args: Bundle?, showFlags: Int) {
            super.onPrepareShow(args, showFlags)
            setUiEnabled(false) // the talk sheet is the whole interface
        }

        override fun onShow(args: Bundle?, showFlags: Int) {
            super.onShow(args, showFlags)
            startAssistantActivity(About.of(args)?.let { TalkActivity.intent(context, it) } ?: TalkActivity.intent(context))
            hide()
        }
    }
}

/**
 * Speech recognition for other apps (Android asks every assistant to offer it): it hears one thing
 * said and returns the text, on this phone or on Talk's server, as the Talk assistant is set.
 */
class SpeechService : RecognitionService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var job: Job? = null
    private var frames: Channel<FloatArray>? = null

    override fun onStartListening(intent: Intent, listener: Callback) {
        job?.cancel()
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            listener.error(SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS)
            return
        }
        job = scope.launch {
            val voice = TalkStore.of(this@SpeechService).load()
            try {
                // The same speech to text a talk uses, on Talk's settings and server: it loads (if it isn't loaded already) while the person speaks.
                val engines = Engines.get(this@SpeechService, voice)
                val speech = Mic.use { listenOnce(listener, voice.pauseMs) }
                if (speech == null) return@launch listener.error(SpeechRecognizer.ERROR_SPEECH_TIMEOUT)
                val text = engines.hearing.await().text(speech)
                if (text.isBlank()) return@launch listener.error(SpeechRecognizer.ERROR_NO_MATCH)
                listener.results(Bundle().apply { putStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION, arrayListOf(text)) })
            } catch (failure: CancellationException) {
                throw failure
            } catch (_: Exception) {
                listener.error(if (voice.onPhone) SpeechRecognizer.ERROR_CLIENT else SpeechRecognizer.ERROR_NETWORK)
            } finally {
                Engines.idle(keep = voice.alwaysListen)
            }
        }
    }

    /** Hears one thing said, telling [listener] as it goes; what was said, or null when nobody spoke. */
    private suspend fun listenOnce(listener: Callback, pauseMs: Int): FloatArray? = coroutineScope {
        VoiceDetector(VoiceModels.folder(this@SpeechService, Stage.VAD), pauseMs).use { detector ->
            val heard = Channel<FloatArray>(capacity = 300, onBufferOverflow = BufferOverflow.DROP_OLDEST).also { frames = it }
            val feed = launch { microphone().collect { heard.trySend(it) } }
            listener.readyForSpeech(Bundle())
            var began = false
            val speech = hear(heard, detector, WAIT_MS) { frame ->
                if (!began && detector.speaking) listener.beginningOfSpeech().also { began = true }
                listener.rmsChanged(decibels(frame))
            }.also { feed.cancel() } ?: detector.cutShort()
            listener.endOfSpeech()
            speech
        }
    }

    /** The caller has heard enough: what was said so far is turned into text. */
    override fun onStopListening(listener: Callback) {
        frames?.close()
    }

    override fun onCancel(listener: Callback) {
        job?.cancel()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    /** How loud [frame] is, in the decibel scale speech apps draw their level meters with. */
    private fun decibels(frame: FloatArray) = 20 * log10(loudness(frame).coerceAtLeast(1e-5f))
}
