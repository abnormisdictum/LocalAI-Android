package app.localchat.talk

import android.content.Context
import app.localchat.core.Body
import app.localchat.core.Http
import app.localchat.core.Upload
import app.localchat.core.all
import app.localchat.core.optional
import app.localchat.core.text
import app.localchat.core.tr
import app.localchat.server.InstalledModel
import app.localchat.server.Models
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.GenerationConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineMoonshineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsKittenModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** Turns speech into text. */
fun interface Transcriber : AutoCloseable {
    suspend fun text(speech: FloatArray): String

    /** Frees the model's memory, for one on the phone. */
    override fun close() {}
}

/** Turns text into speech. */
fun interface Voice : AutoCloseable {
    suspend fun speech(text: String): Pcm

    /** Frees the model's memory, for one on the phone. */
    override fun close() {}
}

/** Speech to text and voice on this phone, or on the server, as the person chose. */
object Speech {

    /** Server capabilities (LocalAI's usecase flags) of models that understand speech, and that speak. */
    const val HEARS = "FLAG_TRANSCRIPT"
    const val SPEAKS = "FLAG_TTS"

    /** Speech to text as Talk's [settings] say, on the phone or on Talk's server. */
    suspend fun transcriber(context: Context, settings: TalkSettings): Transcriber = withContext(Dispatchers.IO) {
        val http = settings.http
        if (settings.onPhone) phoneTranscriber(VoiceModels.folder(context, Stage.STT))
        else settings.serverStt.ifBlank { serverModels(http, HEARS).firstOrNull() ?: error(tr("Talk's server has no speech to text model yet")) }
            .let { model -> Transcriber { speech -> serverText(http, model, speech) } }
    }

    /** The voice replies are read with, as Talk's [settings] say, on the phone or on Talk's server. */
    suspend fun voice(context: Context, settings: TalkSettings): Voice = withContext(Dispatchers.IO) {
        val http = settings.http
        if (settings.onPhone) phoneVoice(VoiceModels.folder(context, Stage.TTS), settings.phoneVoice, settings.speed)
        else serverVoiceModel(settings)?.let { model ->
            val speed = settings.speed.takeIf { takesSpeed(model) && it != 1f }
            Voice { text -> serverSpeech(http, model.id, settings.serverVoice, speed, text) }
        } ?: error(tr("Talk's server has no voice model yet"))
    }

    /** The server's models that can be used with [capability]. */
    suspend fun serverModels(http: Http, capability: String): List<String> = serverDetails(http, capability).map { it.id }

    /** The server's voice model replies are read with: the chosen one, or the first it has. */
    suspend fun serverVoiceModel(settings: TalkSettings): InstalledModel? =
        serverDetails(settings.http, SPEAKS).let { models -> models.firstOrNull { it.id == settings.serverTts } ?: models.firstOrNull() }

    /** Whether a server voice model reads at a chosen speed: only some of LocalAI's voice backends take one per request. */
    fun takesSpeed(model: InstalledModel) = SPEED_BACKENDS.any { it in model.backend.lowercase() }

    private val SPEED_BACKENDS = listOf("kokoro", "mlx-audio")

    private suspend fun serverDetails(http: Http, capability: String) =
        Models.detailed(http).filter { capability in it.capabilities && !it.disabled }

    /** Moonshine on the phone. */
    private fun phoneTranscriber(models: ModelFolder): Transcriber {
        val recognizer = OfflineRecognizer(
            models.assets,
            OfflineRecognizerConfig(
                featConfig = FeatureConfig(sampleRate = RATE, featureDim = 80),
                modelConfig = OfflineModelConfig(
                    moonshine = OfflineMoonshineModelConfig(encoder = models.file("encoder"), mergedDecoder = models.file("decoder")),
                    tokens = models.file("tokens"),
                    numThreads = 2,
                ),
            ),
        )
        return object : Transcriber {
            override suspend fun text(speech: FloatArray) = withContext(Dispatchers.Default) {
                val stream = recognizer.createStream()
                try {
                    stream.acceptWaveform(speech, RATE)
                    recognizer.decode(stream)
                    recognizer.getResult(stream).text.trim()
                } finally {
                    stream.release()
                }
            }

            override fun close() = recognizer.release()
        }
    }

    /** KittenTTS on the phone, reading words by its lexicon and numbers by its rules. */
    private fun phoneVoice(models: ModelFolder, speaker: Int, speed: Float): Voice {
        val tts = OfflineTts(
            models.assets,
            OfflineTtsConfig(
                model = OfflineTtsModelConfig(
                    kitten = OfflineTtsKittenModelConfig(model = models.file(".onnx"), voices = models.file("voices"), tokens = models.file("tokens"), lexicon = models.file("lexicon")),
                    numThreads = 2,
                ),
                ruleFsts = models.optional(".fst"),
            ),
        )
        return object : Voice {
            override suspend fun speech(text: String) = withContext(Dispatchers.Default) {
                tts.generateWithConfig(text, GenerationConfig(sid = speaker, speed = speed)).let { Pcm(it.samples, it.sampleRate) }
            }

            override fun close() = tts.release()
        }
    }

    /** The server's /v1/audio/transcriptions. */
    private suspend fun serverText(http: Http, model: String, speech: FloatArray): String {
        val wav = Wav.encode(Pcm(speech, RATE))
        val reply = http.form("/v1/audio/transcriptions", "file", listOf(Upload("speech.wav", "audio/wav") { wav.inputStream() }), mapOf("model" to model))
        return reply.text("text").trim()
    }

    /** The server's /v1/audio/speech, as a WAV file; without a [voice] the model's own, without a [speed] its own pace. */
    private suspend fun serverSpeech(http: Http, model: String, voice: String, speed: Float?, text: String): Pcm {
        val request = JSONObject().put("model", model).put("input", text).put("response_format", "wav").putOpt("voice", voice.ifBlank { null })
            .putOpt("speed", speed?.toDouble())
        return Wav.decode(http.call("POST", "/v1/audio/speech", Body.Json(request)) { it.all(50 shl 20) })
    }
}
