package app.localchat.create

import androidx.compose.foundation.layout.size
import app.localchat.core.Http
import app.localchat.core.Upload
import app.localchat.core.objects
import app.localchat.core.optional
import app.localchat.core.text
import kotlinx.coroutines.flow.map

/** A voice to speak with: [key] is what the server knows it by; one's own ([id] not empty) can be deleted. */
data class Speaker(val key: String, val name: String, val id: String = "", val deletable: Boolean = false)

/** The voices the server speaks with, and the person's own. */
object Speakers {
    private const val OWN = "/api/voice-profiles"

    /** The voices [model] has. */
    suspend fun of(http: Http, model: String): List<Speaker> = optional(emptyList()) {
        http.get(Http.query("/v1/audio/voices", "model" to model)).objects("data").flatMap { it.objects("voices") }.map { Speaker(it.text("id").ifEmpty { it.text("name") }, it.text("name")) }
    }

    /** The voices that were added; a model that can copy a voice speaks with them. */
    suspend fun own(http: Http): List<Speaker> = optional(emptyList()) {
        http.get(OWN).objects("data").map { Speaker(it.text("voice"), it.text("name"), it.text("id"), it.optBoolean("can_delete", true)) }
    }

    /** Adds a voice from a [recording] (WAV) of someone reading [words], who agreed to it. */
    suspend fun add(http: Http, name: String, language: String, words: String, recording: ByteArray) = http.form(
        OWN, "audio", listOf(Upload("voice.wav", "audio/wav", recording.size.toLong()) { recording.inputStream() }),
        mapOf("name" to name, "language" to language, "transcript" to words, "consent_confirmed" to "true"),
    )

    suspend fun delete(http: Http, id: String) = http.delete(Http.path(OWN, id))
}
