package app.localchat.server

import app.localchat.browser.await
import app.localchat.core.Http
import app.localchat.core.models
import app.localchat.core.objects
import app.localchat.core.optional
import app.localchat.core.text
import app.localchat.core.texts
import app.localchat.core.tr
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.filterNot
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.job
import org.json.JSONObject

/** A model the server's galleries offer. id is "gallery@name", the form install expects. */
data class GalleryModel(val id: String, val name: String, val description: String, val size: String, val installed: Boolean, val tags: List<String> = emptyList())

/** An installed model and its state: switched off ([disabled]), kept loaded ([pinned]) or in memory now ([loaded]). */
data class InstalledModel(
    val id: String,
    val backend: String = "",
    val capabilities: List<String> = emptyList(),
    val disabled: Boolean = false,
    val pinned: Boolean = false,
    val loaded: Boolean = false,
) {
    /** What it can do, in words; what has no word for people, such as counting tokens, is left out. */
    val uses: List<String> get() = USES.filterKeys { it in capabilities }.values.map { tr(it) }.distinct()

    private companion object {
        val USES = mapOf(
            "FLAG_CHAT" to "Chat", "FLAG_VISION" to "Sees pictures", "FLAG_IMAGE" to "Pictures", "FLAG_VIDEO" to "Video", "FLAG_3D" to "3D objects", "FLAG_UPSCALE" to "Enlarges pictures",
            "FLAG_TTS" to "Speech", "FLAG_SOUND_GENERATION" to "Music and sound", "FLAG_TRANSCRIPT" to "Writes down speech", "FLAG_REALTIME_AUDIO" to "Live voice", "FLAG_AUDIO_TRANSFORM" to "Cleans up recordings",
            "FLAG_DETECTION" to "Finds things", "FLAG_DEPTH" to "Depth", "FLAG_FACE_RECOGNITION" to "Faces", "FLAG_SPEAKER_RECOGNITION" to "Voices",
            "FLAG_EMBEDDINGS" to "Knowledge search", "FLAG_RERANK" to "Knowledge search", "FLAG_TOKEN_CLASSIFY" to "Privacy filter", "FLAG_VAD" to "Hears when someone speaks",
        )
    }
}

/**
 * An install or removal the server works on, started here or elsewhere: how far it is (0 to 100, and in
 * bytes when it downloads), or why it failed ([error]), until the person has seen that.
 */
data class ModelJob(
    val id: String,
    val model: String,
    val name: String,
    val removing: Boolean = false,
    val queued: Boolean = false,
    val progress: Int = 0,
    val bytes: Long = 0,
    val total: Long = 0,
    val error: String = "",
    val cancellable: Boolean = false,
)

/** A model LocalAI recommends: what it downloads and needs in memory, and whether that [fit]s ("fits", or anything else when it hardly does). */
data class Pick(val id: String, val name: String, val bytes: Long, val memory: Long, val fit: String, val reason: String, val installed: Boolean)

/** What suits a server with this much [memory]. */
data class Recommended(val memory: Long, val picks: List<Pick>)

/** Model management: what is installed, what the galleries offer, install and remove, load and unload. */
object Models {

    /** The models in memory now. */
    suspend fun loaded(http: Http): List<String> = optional(emptyList()) { http.get("/system").objects("loaded_models").map { it.text("id") } }

    /** Installed models with their state; servers without the detailed list give names only. */
    suspend fun detailed(http: Http): List<InstalledModel> = coroutineScope {
        val running = async { loaded(http) }
        val list = optional(null) { http.get("/api/models/capabilities") }
        val loaded = running.await()
        list ?: return@coroutineScope http.models().map { InstalledModel(it, loaded = it in loaded) }
        list.objects("data").map {
            val id = it.getString("id")
            InstalledModel(id, it.text("backend"), it.texts("capabilities"), it.optBoolean("disabled"), it.optBoolean("pinned"), id in loaded)
        }
    }

    /** The engine that runs [model]; "" when the server doesn't say. */
    suspend fun backend(http: Http, model: String): String = detailed(http).find { it.id == model }?.backend.orEmpty()

    /** Loads a model into memory now, so the first reply comes quicker. */
    suspend fun load(http: Http, name: String) = http.post("/backend/load", JSONObject().put("model", name))

    /** Frees the memory a model holds; it loads again when next used. */
    suspend fun unload(http: Http, name: String) = http.post("/backend/shutdown", JSONObject().put("model", name))

    /** A disabled model stays installed but can't be used. */
    suspend fun setEnabled(http: Http, name: String, on: Boolean) =
        http.put(Http.path("/models/toggle-state", name) + if (on) "/enable" else "/disable", JSONObject())

    /** A pinned model is never unloaded to make room for another. */
    suspend fun setPinned(http: Http, name: String, on: Boolean) =
        http.put(Http.path("/models/toggle-pinned", name) + if (on) "/pin" else "/unpin", JSONObject())

    /** Reads the model files on the server again, after changes made outside LocalAI. */
    suspend fun reloadAll(http: Http) = http.post("/models/reload")

    suspend fun gallery(http: Http): List<GalleryModel> =
        http.list("/models/available").map { json ->
            GalleryModel(
                id = json.optJSONObject("gallery")?.text("name").orEmpty() + "@" + json.getString("name"),
                name = json.getString("name"),
                description = json.text("description").trim(),
                size = json.text("size"),
                installed = json.optBoolean("installed"),
                tags = json.texts("tags"),
            )
        }

    /** What suits this server, as LocalAI's makers picked it. */
    suspend fun recommended(http: Http): Recommended = http.get("/api/models/recommended").let { json ->
        Recommended(json.optJSONObject("hardware")?.optLong("memory_bytes") ?: 0, json.objects("models").map {
            Pick(it.text("id"), it.text("name"), it.optLong("size_bytes"), it.optLong("memory_bytes"), it.text("fit"), it.text("reason"), it.optBoolean("installed"))
        })
    }

    /** Asks the server to install a gallery model; it is then one of the [jobs]. */
    suspend fun install(http: Http, id: String) = http.post(Http.path("/api/models/install", id))

    /** Asks the server to remove a model and its files; it is then one of the [jobs]. */
    suspend fun remove(http: Http, name: String) = http.post(Http.path("/api/models/delete", name))

    /** What the server installs or removes now (models and the engines they need), and what failed. Finished ones are gone from it. */
    suspend fun jobs(http: Http): List<ModelJob> =
        http.get("/api/operations").objects("operations").filterNot { it.optBoolean("isAddon") || it.optBoolean("isPlugin") }.map {
            ModelJob(
                it.getString("jobID"), it.text("id"), it.text("name"), it.optBoolean("isDeletion"), it.optBoolean("isQueued"),
                it.optInt("progress"), it.optLong("currentBytes"), it.optLong("totalBytes"), it.text("error"), it.optBoolean("cancellable"),
            )
        }

    /** Stops a download but keeps what is there: installing the model again goes on from it. */
    suspend fun pause(http: Http, job: ModelJob) = http.post(Http.path("/api/operations", job.id) + "/pause")

    /** Starts a failed install again, as it was asked for. */
    suspend fun retry(http: Http, job: ModelJob) = http.post(Http.path("/api/operations", job.id) + "/retry")

    /** Stops a running [job], or takes a failed one off the list. */
    suspend fun end(http: Http, job: ModelJob) =
        http.post(Http.path("/api/operations", job.id) + if (job.error.isEmpty()) "/cancel" else "/dismiss")
}
