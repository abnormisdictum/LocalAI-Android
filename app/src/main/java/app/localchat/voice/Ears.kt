package app.localchat.voice

import android.os.SystemClock
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.KeywordSpotter
import com.k2fsa.sherpa.onnx.KeywordSpotterConfig
import com.k2fsa.sherpa.onnx.OnlineModelConfig
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig
import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.TenVadModelConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig
import kotlinx.coroutines.channels.ReceiveChannel

/** Listens for the wake phrase, given as the model's [keyword] line (see [WakePhrase.keyword]). */
class WakeWord(models: ModelFolder, keyword: String) : AutoCloseable {
    private val spotter = KeywordSpotter(
        models.assets,
        KeywordSpotterConfig(
            featConfig = FeatureConfig(sampleRate = RATE, featureDim = 80),
            modelConfig = OnlineModelConfig(
                transducer = OnlineTransducerModelConfig(encoder = models.file("encoder"), decoder = models.file("decoder"), joiner = models.file("joiner")),
                tokens = models.file("tokens"),
                modelType = "zipformer2",
                numThreads = 1,
            ),
            keywordsFile = models.file("keywords"),
        ),
    )
    private val stream = spotter.createStream(keyword)

    /** True when [frame] finishes the wake phrase. */
    fun heard(frame: FloatArray): Boolean {
        stream.acceptWaveform(frame, RATE)
        while (spotter.isReady(stream)) {
            spotter.decode(stream)
            if (spotter.getResult(stream).keyword.isNotEmpty()) {
                spotter.reset(stream)
                return true
            }
        }
        return false
    }

    override fun close() {
        stream.release()
        spotter.release()
    }
}

/**
 * Hears when someone speaks and when they stop: [utterance] gives back what was said once a pause of
 * [pauseMs] follows it. The model is Silero VAD, or TEN VAD when the fetched file is named so.
 */
class VoiceDetector(models: ModelFolder, pauseMs: Int) : AutoCloseable {
    private val vad = models.file(".onnx").let { model ->
        val pause = pauseMs / 1000f
        Vad(
            models.assets,
            if (models.has("ten")) VadModelConfig(tenVadModelConfig = TenVadModelConfig(model, minSilenceDuration = pause, maxSpeechDuration = 30f))
            else VadModelConfig(sileroVadModelConfig = SileroVadModelConfig(model, minSilenceDuration = pause, maxSpeechDuration = 30f)),
        )
    }

    /** True while someone is speaking now. */
    val speaking get() = vad.isSpeechDetected()

    /** Adds [frame]; returns what was said when it ends a stretch of speech, otherwise null. */
    fun utterance(frame: FloatArray): FloatArray? {
        vad.acceptWaveform(frame)
        if (vad.empty()) return null
        return vad.front().samples.also { vad.clear() }
    }

    /** Forgets what it has heard, to start listening afresh. */
    fun reset() = vad.reset()

    /** What is being said now, cut short, when listening has to stop before a pause; null when nobody is speaking. */
    fun cutShort(): FloatArray? {
        vad.flush()
        return if (vad.empty()) null else vad.front().samples.also { vad.clear() }
    }

    override fun close() = vad.release()
}

/**
 * Waits for someone to speak, then for the pause after it, and gives back what was said; null when
 * nobody starts speaking within [waitMs], or the [frames] are closed. [onFrame] sees every frame, for a level meter.
 */
suspend fun hear(frames: ReceiveChannel<FloatArray>, detector: VoiceDetector, waitMs: Long, onFrame: (FloatArray) -> Unit = {}): FloatArray? {
    val until = SystemClock.elapsedRealtime() + waitMs
    while (true) {
        val frame = frames.receiveCatching().getOrNull() ?: return null
        onFrame(frame)
        detector.utterance(frame)?.let { return it }
        if (!detector.speaking && SystemClock.elapsedRealtime() > until) return null
    }
}
