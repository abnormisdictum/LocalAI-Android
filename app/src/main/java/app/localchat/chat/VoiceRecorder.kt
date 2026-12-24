package app.localchat.chat

import android.content.Context
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** Now, for naming a photo or voice note so it never replaces an earlier one in the chat's folder. */
fun stamp(): String = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH.mm.ss"))

/** Records one voice note from the microphone into [file], as AAC in an MP4 file; recording starts at once. */
class VoiceRecorder(context: Context, private val file: File = File(outbox(context.cacheDir), "Voice note ${stamp()}.m4a")) {
    private val started = SystemClock.elapsedRealtime()
    private val recorder = (if (Build.VERSION.SDK_INT >= 31) MediaRecorder(context) else @Suppress("DEPRECATION") MediaRecorder()).apply {
        setAudioSource(MediaRecorder.AudioSource.MIC)
        setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
        setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
        setAudioSamplingRate(44_100)
        setAudioEncodingBitRate(96_000)
        setOutputFile(file.path)
        prepare()
        start()
    }

    val seconds get() = ((SystemClock.elapsedRealtime() - started) / 1000).toInt()

    /** How loud it was since the last call, from 0 to 1, for the waveform. */
    fun level() = recorder.maxAmplitude / 32_767f

    /** Ends the recording and gives the note to attach; null when it was too short to keep. */
    fun finish(): PendingFile? {
        val length = seconds
        val kept = runCatching { recorder.stop() }.isSuccess
        recorder.release()
        if (!kept) file.delete()
        return if (kept) PendingFile(Uri.fromFile(file), file.name, "audio/mp4", file.length(), length, temporary = file) else null
    }

    fun discard() {
        val _ = runCatching { recorder.stop() }
        recorder.release()
        file.delete()
    }
}
