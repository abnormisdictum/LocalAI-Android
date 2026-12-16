package app.localchat.voice

import android.content.Context
import com.k2fsa.sherpa.onnx.SpeakerEmbeddingExtractor
import com.k2fsa.sherpa.onnx.SpeakerEmbeddingExtractorConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import kotlin.math.sqrt

/**
 * "Only my voice": a voice print made from a few sentences the person reads once. It is kept in this
 * app's own storage on the phone, never sent anywhere; the recordings themselves are not kept.
 */
object VoicePrint {
    /** How alike two prints must be (cosine) to be the same voice. */
    private const val SAME_VOICE = 0.5f

    private fun file(context: Context) = File(context.filesDir, "voice/print")

    fun exists(context: Context) = file(context).isFile

    fun forget(context: Context) = file(context).delete()

    fun load(context: Context): FloatArray? = runCatching {
        DataInputStream(file(context).inputStream().buffered()).use { input -> FloatArray(input.readInt()) { input.readFloat() } }
    }.getOrNull()

    /** Saves the average of [prints], one per sentence read. */
    fun save(context: Context, prints: List<FloatArray>) {
        val average = unit(FloatArray(prints.first().size) { index -> prints.sumOf { it[index].toDouble() }.toFloat() })
        file(context).apply { parentFile?.mkdirs() }.outputStream().buffered().let(::DataOutputStream).use { output ->
            output.writeInt(average.size)
            average.forEach(output::writeFloat)
        }
    }

    /** Whether [print] is the voice of [mine]. */
    fun same(print: FloatArray, mine: FloatArray) = print.indices.sumOf { (print[it] * mine[it]).toDouble() } >= SAME_VOICE

    private fun unit(vector: FloatArray): FloatArray {
        val length = sqrt(vector.sumOf { (it * it).toDouble() }).toFloat().takeIf { it > 0f } ?: 1f
        return FloatArray(vector.size) { vector[it] / length }
    }

    /** What the person reads to make their print: everyday sentences with a good spread of sounds. */
    val SENTENCES = listOf(
        "The quick bus to the forest leaves at nine on Saturday.",
        "Please remind me to call my sister tomorrow evening.",
        "What will the weather be like over the weekend?",
    )

    /**
     * Listens to the person read each of [SENTENCES] (telling [onSentence] which is next) and saves their
     * print; fails when nothing is heard for ten seconds. Callers check the microphone permission first.
     */
    suspend fun enroll(context: Context, onSentence: (Int) -> Unit) = coroutineScope {
        val mic = Channel<FloatArray>(capacity = 300, onBufferOverflow = BufferOverflow.DROP_OLDEST)
        val feed = launch { microphone().collect { mic.trySend(it) } }
        try {
            VoiceDetector(VoiceModels.folder(context, Stage.VAD), 800).use { detector ->
                Maker(VoiceModels.folder(context, Stage.SPEAKER)).use { maker ->
                    val prints = SENTENCES.indices.map { index ->
                        onSentence(index)
                        while (mic.tryReceive().isSuccess) continue
                        detector.reset()
                        maker.print(hear(mic, detector, 10_000) ?: error("Nothing was heard. Try again a little closer to the phone."))
                    }
                    withContext(Dispatchers.IO) { save(context, prints) }
                }
            }
        } finally {
            feed.cancel()
        }
    }

    /** Makes voice prints from speech, with the bundled (or fetched) speaker model. */
    class Maker(models: ModelFolder) : AutoCloseable {
        private val extractor = SpeakerEmbeddingExtractor(models.assets, SpeakerEmbeddingExtractorConfig(model = models.file(".onnx"), numThreads = 2))

        fun print(speech: FloatArray): FloatArray {
            val stream = extractor.createStream()
            try {
                stream.acceptWaveform(speech, RATE)
                stream.inputFinished()
                return unit(extractor.compute(stream))
            } finally {
                stream.release()
            }
        }

        override fun close() = extractor.release()
    }
}
