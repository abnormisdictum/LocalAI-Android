package app.localchat.voice

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

/** The rate every model here listens at. */
const val RATE = 16_000

/** How the app's speech is played: as an assistant speaking, so the phone routes and ducks it as such. */
val assistantAudio: AudioAttributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()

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
        record.release()
    }
}.flowOn(Dispatchers.IO)

/** Plays [pcm] as an assistant's speech and returns when it has been heard, or stops at once when cancelled. */
suspend fun play(pcm: Pcm) = withContext(Dispatchers.IO) {
    val track = AudioTrack.Builder()
        .setAudioAttributes(assistantAudio)
        .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_FLOAT).setSampleRate(pcm.rate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
        .setBufferSizeInBytes(pcm.rate * 4 / 2)
        .setTransferMode(AudioTrack.MODE_STREAM)
        .build()
    try {
        track.play()
        var written = 0
        while (written < pcm.samples.size && isActive) {
            val count = track.write(pcm.samples, written, minOf(pcm.rate / 10, pcm.samples.size - written), AudioTrack.WRITE_BLOCKING)
            check(count > 0) { "The speaker stopped" }
            written += count
        }
        track.stop() // plays out what is still buffered
        while (track.playbackHeadPosition < written && track.playState != AudioTrack.PLAYSTATE_STOPPED) delay(20)
    } finally {
        track.pause()
        track.flush()
        track.release()
    }
}
