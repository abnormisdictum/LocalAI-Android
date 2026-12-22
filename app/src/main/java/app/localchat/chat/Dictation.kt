package app.localchat.chat

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import app.localchat.Feedback
import app.localchat.Session
import app.localchat.browser.await
import app.localchat.core.text
import app.localchat.core.tr
import app.localchat.talk.Mic
import app.localchat.talk.Speech
import app.localchat.talk.Stage
import app.localchat.talk.Talk.Phase
import app.localchat.talk.TalkStore
import app.localchat.talk.VoiceDetector
import app.localchat.talk.VoiceModels
import app.localchat.talk.loudness
import app.localchat.talk.microphone
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Writes what the person says into the message box, a sentence at a time, until they finish it.
 * Nothing is recorded to a file: the sound is turned into words and forgotten.
 */
class Dictation(private val context: Context, private val session: Session, private val feedback: Feedback, private val scope: CoroutineScope, private val write: (String) -> Unit) {
    enum class Phase { OFF, LISTENING, WRITING }

    /** Listening, or (once finished) still turning the last words into text. */
    var phase by mutableStateOf(Phase.OFF); private set

    /** How loud it is now, from 0 to 1. */
    var level = 0f; private set
    private var job: Job? = null

    /** Starts listening; callers check the microphone permission first. */
    fun start() {
        if (phase != Phase.OFF) return
        phase = Phase.LISTENING
        job = feedback.attempt(within = scope) { try { Mic.use { listen() } } finally { phase = Phase.OFF } }
    }

    /** Stops listening; what was said last is still written. */
    fun finish() {
        if (phase == Phase.LISTENING) phase = Phase.WRITING
    }

    /** Stops at once; words not written yet are forgotten. */
    fun cancel() {
        job?.cancel()
    }

    private suspend fun listen() = coroutineScope {
        val settings = withContext(Dispatchers.IO) { chatSpeech(TalkStore.of(context).load(), session.config) }
        val loading = async(Dispatchers.IO) { Speech.transcriber(context, settings) }
        val detector = withContext(Dispatchers.IO) { VoiceDetector(VoiceModels.folder(context, Stage.VAD), settings.pauseMs) }
        try {
            // Sound waits in memory while words are worked out, so nothing said meanwhile is missed.
            microphone().takeWhile { phase == Phase.LISTENING }.onEach { level = (loudness(it) * 6).coerceAtMost(1f) }.buffer(Channel.UNLIMITED).collect { frame ->
                withContext(Dispatchers.Default) { detector.utterance(frame) }?.let { write(loading.await().text(it)) }
            }
            detector.cutShort()?.let { write(loading.await().text(it)) }
        } finally {
            detector.close()
            // A model still loading can't be stopped, only let go once it is there.
            withContext(NonCancellable) { runCatching { loading.await().close() } }
        }
    }
}

/** A microphone button that writes what is said with [write]; while it listens, a tap ends it. */
@Composable
fun DictateButton(session: Session, feedback: Feedback, write: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val latest by rememberUpdatedState(write)
    val dictation = remember { Dictation(context.applicationContext, session, feedback, scope) { latest(it) } }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) dictation.start() }
    IconButton(
        onClick = {
            if (dictation.phase != Dictation.Phase.OFF) dictation.finish()
            else if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) dictation.start()
            else ask.launch(Manifest.permission.RECORD_AUDIO)
        },
        enabled = dictation.phase != Dictation.Phase.WRITING,
    ) { if (dictation.phase == Dictation.Phase.OFF) Icon(Icons.Outlined.Mic, tr("Dictate")) else Icon(Icons.Outlined.Stop, tr("Stop dictating"), tint = MaterialTheme.colorScheme.error) }
}
