package app.localchat.voice

import android.content.Context
import app.localchat.Api
import app.localchat.Models
import app.localchat.ServerConfig
import app.localchat.Upload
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
fun interface Transcriber {
    suspend fun text(speech: FloatArray): String

    /** Frees the model's memory, for one on the phone. */
    fun close() {}
}

/** Turns text into speech. */
fun interface Voice {
    suspend fun speech(text: String): Pcm

    /** Frees the model's memory, for one on the phone. */
    fun close() {}
}

/** Speech to text and voice on this phone, or on the server, as the person chose. */
object Speech {

    /** Server capabilities (LocalAI's usecase flags) of models that understand speech, and that speak. */
    const val HEARS = "FLAG_TRANSCRIPT"
    const val SPEAKS = "FLAG_TTS"

    suspend fun transcriber(context: Context, config: ServerConfig, settings: VoiceSettings): Transcriber = withContext(Dispatchers.IO) {
        if (settings.onPhone) phoneTranscriber(VoiceModels.folder(context, Stage.STT))
        else settings.serverStt.ifBlank { serverModels(config, HEARS).firstOrNull() ?: error("Your server has no speech to text model yet") }
            .let { model -> Transcriber { speech -> serverText(config, model, speech) } }
    }

    suspend fun voice(context: Context, config: ServerConfig, settings: VoiceSettings): Voice = withContext(Dispatchers.IO) {
        if (settings.onPhone) phoneVoice(VoiceModels.folder(context, Stage.TTS), settings.phoneVoice)
        else settings.serverTts.ifBlank { serverModels(config, SPEAKS).firstOrNull() ?: error("Your server has no voice model yet") }
            .let { model -> Voice { text -> serverSpeech(config, model, settings.serverVoice, text) } }
    }

    /** The server's models that can be used with [capability]. */
    suspend fun serverModels(config: ServerConfig, capability: String): List<String> =
        Models.detailed(config).filter { capability in it.capabilities && !it.disabled }.map { it.id }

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
    private fun phoneVoice(models: ModelFolder, speaker: Int): Voice {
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
                tts.generateWithConfig(text, GenerationConfig(sid = speaker)).let { Pcm(it.samples, it.sampleRate) }
            }

            override fun close() = tts.release()
        }
    }

    /** The server's /v1/audio/transcriptions. */
    private suspend fun serverText(config: ServerConfig, model: String, speech: FloatArray): String {
        val wav = Wav.encode(Pcm(speech, RATE))
        val reply = Api.form(config, "/v1/audio/transcriptions", "file", listOf(Upload("speech.wav", "audio/wav") { wav.inputStream() }), mapOf("model" to model))
        return JSONObject(reply).optString("text").trim()
    }

    /** The server's /v1/audio/speech, as a WAV file; without a [voice] the model's own. */
    private suspend fun serverSpeech(config: ServerConfig, model: String, voice: String, text: String): Pcm {
        val request = JSONObject().put("model", model).put("input", text).put("response_format", "wav").putOpt("voice", voice.ifBlank { null })
        return Wav.decode(Api.postBytes(config, "/v1/audio/speech", request.toString()))
    }
}
