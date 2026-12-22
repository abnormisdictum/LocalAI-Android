package app.localchat.files

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.view.SurfaceHolder
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File

/** Plays one sound or video file from this phone, with other apps' sound paused meanwhile. */
class Player(context: Context, file: File) {
    var playing by mutableStateOf(false); private set
    var failed by mutableStateOf(false); private set

    /** The length in milliseconds, 0 until it is known. */
    var length by mutableIntStateOf(0); private set

    /** A video's width by its height, 0 while there is no picture. */
    var shape by mutableFloatStateOf(0f); private set

    private val audio = context.getSystemService(AudioManager::class.java)
    private val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build()
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN).setAudioAttributes(attributes).setOnAudioFocusChangeListener { if (it < 0) pause() }.build()
    private val media = MediaPlayer().apply {
        setAudioAttributes(attributes)
        setOnPreparedListener { length = it.duration.coerceAtLeast(0) }
        setOnVideoSizeChangedListener { _, width, height -> if (height > 0) shape = width.toFloat() / height }
        setOnCompletionListener { this@Player.pause() }
        setOnErrorListener { _, _, _ -> failed = true; playing = false; true }
    }

    init {
        runCatching { media.setDataSource(file.path); media.prepareAsync() }.onFailure { failed = true }
    }

    /** Where it is, in milliseconds. */
    val at get() = if (length > 0) media.currentPosition else 0

    fun play() {
        if (length == 0 || failed || audio.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return
        media.start()
        playing = true
    }

    fun pause() {
        if (playing && media.isPlaying) media.pause()
        playing = false
        audio.abandonAudioFocusRequest(focus)
    }

    fun seek(to: Int) {
        if (length > 0) media.seekTo(to.toLong(), MediaPlayer.SEEK_CLOSEST)
    }

    /** Draws a video on [surface], or nowhere. */
    fun show(surface: SurfaceHolder?) = media.setDisplay(surface)

    fun close() {
        pause()
        length = 0
        media.release()
    }
}
