package app.localchat.talk

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.AudioEffect
import android.media.audiofx.NoiseSuppressor
import android.os.SystemClock
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

/** The rate every model here listens at. */
const val RATE = 16_000

/** The soft, low tick that says a talk is still working: too short and quiet to be taken for a voice. */
val tick = Pcm(FloatArray(RATE / 8) { at -> (0.12 * sin(2 * PI * 330 * at / RATE) * exp(-30.0 * at / RATE)).toFloat() }, RATE)

/** How the app's speech is played: as an assistant speaking, so the phone routes and ducks it as such. */
val assistantAudio: AudioAttributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()

/**
 * Who listens with the microphone besides the wake listener: talks and the speech service other apps
 * call. Each one holds it while it [use]s it, so one ending never frees it for another still
 * listening; the wake listener steps aside while it is [busy].
 */
object Mic {
    private val users = MutableStateFlow(0)

    /** True while a talk or the speech service listens. */
    val busy: Flow<Boolean> = users.map { it > 0 }.distinctUntilChanged()

    /** Runs [block] with the microphone held. */
    suspend fun <T> use(block: suspend () -> T): T {
        users.update { it + 1 }
        try {
            return block()
        } finally {
            users.update { it - 1 }
        }
    }
}

/**
 * The microphone, 16 kHz mono, in 0.1 s frames for as long as it is collected; it is released as
 * soon as collecting stops. [source] VOICE_COMMUNICATION cancels the phone's own speaker (for talking
 * over a reply); VOICE_RECOGNITION hears best otherwise. Callers check the microphone permission first.
 */
@SuppressLint("MissingPermission")
fun microphone(source: Int = MediaRecorder.AudioSource.VOICE_RECOGNITION): Flow<FloatArray> = flow {
    val frame = RATE / 10
    val size = maxOf(AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_FLOAT), frame * 4 * 4)
    val record = AudioRecord(source, RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_FLOAT, size)
    // The phone's own echo cancelling and noise reduction, where it has them: its voice must not sound like the person's.
    val cleaners = listOfNotNull(
        if (AcousticEchoCanceler.isAvailable()) AcousticEchoCanceler.create(record.audioSessionId) else null,
        if (NoiseSuppressor.isAvailable()) NoiseSuppressor.create(record.audioSessionId) else null,
    ).onEach { it.enabled = true }
    try {
        check(record.state == AudioRecord.STATE_INITIALIZED) { "The microphone is not available" }
        record.startRecording()
        while (currentCoroutineContext().isActive) {
            val samples = FloatArray(frame)
            val read = record.read(samples, 0, frame, AudioRecord.READ_BLOCKING)
            check(read >= 0) { "The microphone stopped" }
            if (read > 0) emit(if (read == frame) samples else samples.copyOf(read))
        }
    } finally {
        cleaners.forEach(AudioEffect::release)
        record.release()
    }
}.flowOn(Dispatchers.IO)

/**
 * Plays [pcm] as an assistant's speech and returns once all of it has been heard, or stops at once when
 * cancelled. Half a second of silence follows the speech, so the speaker starts even on a short
 * sentence; only that silence is dropped at the end.
 */
suspend fun play(pcm: Pcm) = withContext(Dispatchers.IO) {
    val track = AudioTrack.Builder()
        .setAudioAttributes(assistantAudio)
        .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_FLOAT).setSampleRate(pcm.rate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
        .setBufferSizeInBytes(pcm.rate * 4 / 2)
        .setTransferMode(AudioTrack.MODE_STREAM)
        .build()
    val samples = pcm.samples + FloatArray(pcm.rate / 2)
    try {
        track.play()
        var written = 0
        while (written < samples.size) {
            ensureActive()
            val count = track.write(samples, written, minOf(pcm.rate / 10, samples.size - written), AudioTrack.WRITE_BLOCKING)
            check(count > 0) { "The speaker stopped" }
            written += count
        }
        // The head counts what the speaker has played; give it the speech's length and a second more at most.
        val until = SystemClock.elapsedRealtime() + pcm.samples.size * 1_000L / pcm.rate + 1_000
        while (track.playbackHeadPosition < pcm.samples.size && SystemClock.elapsedRealtime() < until) delay(20)
    } finally {
        track.pause()
        track.flush()
        track.release()
    }
}
