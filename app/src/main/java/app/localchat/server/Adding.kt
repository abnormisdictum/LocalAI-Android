package app.localchat.server

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.key
import app.localchat.core.Http
import app.localchat.core.ServerError
import app.localchat.core.objects
import app.localchat.core.text
import app.localchat.core.texts
import app.localchat.core.tr
import app.localchat.inbox.answer
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

/** A model found on Hugging Face, Ollama or another place the server searches. [link] is what adding it takes. */
data class Found(val link: String, val title: String, val from: String, val downloads: Long, val bytes: Long, val installed: Boolean)

/** One size of a model that can be added: [keep] is what the server calls it. */
data class Variant(val keep: String, val label: String, val bytes: Long, val best: Boolean)

/** What is behind a link: a model with its [variants]; [memory] is what the best one needs, 0 when that isn't known. */
data class Offered(val link: String, val title: String, val about: String, val engine: String, val license: String, val gated: Boolean, val variants: List<Variant>, val memory: Long, val installed: Boolean, val trouble: String)

/** Which engine should run a model that several can run. */
class ManyEngines(val engines: List<String>) : Exception(tr("Several engines can run this model. Pick one under More settings."))

/** Adding models from outside the gallery. The server does the asking and the downloading, never the phone. */
object Adding {

    /** Models for [words] on the places the server searches, the most downloaded first, and what went wrong with some of them. */
    suspend fun search(http: Http, words: String): Pair<List<Found>, String> = http.get(Http.query("/api/models/search", "q" to words, "limit" to 20)).let { json ->
        val names = json.objects("providers").associate { it.text("name") to it.text("title").ifEmpty { it.text("name") } }
        json.objects("results").map {
            Found(it.text("uri"), it.text("title").ifEmpty { it.text("id") }, names[it.text("provider")] ?: it.text("provider"), it.optLong("downloads"), it.optLong("size_bytes"), it.optBoolean("installed"))
        }.sortedByDescending(Found::downloads) to json.objects("providers").filter { !it.optBoolean("ok") && !it.optBoolean("unsupported") }.joinToString("\n") { "${names[it.text("name")]}: ${it.text("error")}" }
    }

    /** Whether the server can look into [link] before adding it; a plain file is only added. */
    fun canLook(link: String) = SCHEMES.any(link::startsWith)

    /** [text] as the server knows it: a page of Hugging Face is a repository there. */
    fun link(text: String): String = text.trim().let { it.removePrefix("https://").removePrefix("http://").removePrefix("www.") }.let { plain ->
        when {
            plain.startsWith("huggingface.co/") || plain.startsWith("hf.co/") -> plain.substringAfter('/').substringBefore('?').split('/').let { parts -> if (parts.size == 2) "huggingface://" + parts.joinToString("/") else text.trim() }
            plain.startsWith("ollama.com/library/") -> "ollama://" + plain.removePrefix("ollama.com/library/")
            else -> text.trim()
        }
    }

    suspend fun look(http: Http, link: String): Offered {
        val files = http.get(Http.query("/api/models/remote/files", "uri" to link))
        val memory = try {
            http.get(Http.query("/api/models/remote/estimate", "uri" to link)).optJSONObject("estimates")?.let { it.optJSONObject(it.keys().asSequence().firstOrNull().orEmpty()) }?.optLong("vramBytes") ?: 0
        } catch (_: ServerError) {
            0L
        }
        return Offered(
            link, files.text("id").substringAfterLast('/'), files.text("description"), files.text("backend"), files.text("license"), files.optBoolean("gated"),
            files.objects("variants").map { Variant(it.text("preference"), it.text("quantization").ifEmpty { it.text("file") }, it.optLong("size_bytes"), it.optBoolean("recommended")) },
            memory, files.optBoolean("installed"), files.text("import_error"),
        )
    }

    /** Asks the server to add what is behind [link]; it is then one of the server's jobs. */
    suspend fun add(http: Http, link: String, variant: String = "", name: String = "", engine: String = "", about: String = "") {
        val wishes = mapOf("quantizations" to variant, "name" to name, "backend" to engine, "description" to about).filterValues(String::isNotBlank)
        try {
            http.post("/models/import-uri", JSONObject().put("uri", link).put("preferences", JSONObject(wishes)))
        } catch (refused: ServerError) {
            throw refused.json?.texts("candidates")?.takeIf { it.isNotEmpty() }?.let(::ManyEngines) ?: refused
        }
    }

    private val SCHEMES = listOf("huggingface://", "ollama://", "pirateface://")
}

/** A model another server offers, and what it is for. */
data class FarModel(val id: String, val uses: List<String>) {
    fun json(): JSONObject = JSONObject().put("id", id).put("usecases", JSONArray(uses))
}

/** Another server whose models this one uses: the [entries] are here, the [fresh] ones could be. */
data class FarServer(val id: String, val name: String, val kind: String, val status: String, val error: String, val entries: List<String>, val fresh: List<FarModel>) {
    val shown
        get() = when (status) {
            "ok" -> tr("Online")
            "never" -> tr("Not asked yet")
            "auth_failed" -> tr("Key refused")
            else -> tr("Not reachable")
        }
}

/** Other servers whose models this server uses. The server talks to them, and their keys stay there. */
object FarServers {
    private const val BASE = "/api/remotes"

    suspend fun list(http: Http): List<FarServer> = http.get(BASE).objects("data").map {
        FarServer(it.text("id"), it.text("name"), it.text("kind"), it.text("status"), it.text("last_error"), it.texts("entries"), models(it, "new"))
    }

    private fun models(json: JSONObject, name: String) = json.objects(name).map { FarModel(it.text("id"), it.texts("usecases")) }

    /** What the server at [url] offers; it is refused with the reason when this one can't use it. */
    suspend fun test(http: Http, kind: String, url: String, key: String): List<FarModel> = http.post("$BASE/test", body(kind, url, key)).let { answer ->
        check(answer.optBoolean("ok")) {
            when (answer.text("step")) {
                "invalid_url" -> tr("That isn't an address of a server.")
                "unreachable" -> tr("Your server can't reach it.")
                "auth" -> tr("It refused the key.")
                "no_models" -> tr("It offers no models.")
                else -> answer.text("message").ifEmpty { tr("Your server can't use it.") }
            }
        }
        models(answer, "models")
    }

    suspend fun add(http: Http, kind: String, name: String, url: String, key: String, models: List<FarModel>) =
        http.post(BASE, body(kind, url, key).put("name", name).put("models", JSONArray(models.map(FarModel::json))))

    /** Joins a LocalAI by the [invite] it made, with every model it offers. */
    suspend fun join(http: Http, name: String, invite: String) = http.post(BASE, JSONObject().put("kind", "localai").put("name", name).put("invite", invite))

    private fun body(kind: String, url: String, key: String) = JSONObject().put("kind", kind).put("url", url.trim()).put("api_key", key.trim())

    suspend fun refresh(http: Http, server: FarServer) = http.post(Http.path(BASE, server.id) + "/refresh")

    suspend fun adopt(http: Http, server: FarServer, models: List<FarModel>) = http.post(Http.path(BASE, server.id) + "/adopt", JSONObject().put("models", JSONArray(models.map(FarModel::json))))

    /** Forgets it, and with it the models that came from it. */
    suspend fun remove(http: Http, server: FarServer) = http.delete(Http.path(BASE, server.id))
}
