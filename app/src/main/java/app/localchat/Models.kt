package app.localchat

import org.json.JSONArray
import org.json.JSONObject

/** A model the server's galleries offer. id is "gallery@name", the form install expects. */
data class GalleryModel(val id: String, val name: String, val description: String, val size: String, val installed: Boolean)

/** An installed model and its state: switched off ([disabled]), kept loaded ([pinned]) or in memory now ([loaded]). */
data class InstalledModel(
    val id: String,
    val backend: String = "",
    val capabilities: List<String> = emptyList(),
    val disabled: Boolean = false,
    val pinned: Boolean = false,
    val loaded: Boolean = false,
)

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

/** Model management: what is installed, what the galleries offer, install and remove, load and unload. */
object Models {

    suspend fun installed(config: ServerConfig): List<String> =
        Json.objects(JSONObject(Api.get(config, "/v1/models")).getJSONArray("data")).map { it.getString("id") }

    /** Installed models with their state; servers without the detailed list give names only. */
    suspend fun detailed(config: ServerConfig): List<InstalledModel> {
        val loaded = runCatching { Json.objects(JSONObject(Api.get(config, "/system")).optJSONArray("loaded_models")).map { it.optString("id") }.toSet() }.getOrDefault(emptySet())
        val list = runCatching { JSONObject(Api.get(config, "/api/models/capabilities")) }.getOrNull()
            ?: return installed(config).map { InstalledModel(it, loaded = it in loaded) }
        return Json.objects(list.optJSONArray("data")).map {
            val id = it.getString("id")
            InstalledModel(id, it.optString("backend"), Json.strings(it.optJSONArray("capabilities")), it.optBoolean("disabled"), it.optBoolean("pinned"), id in loaded)
        }
    }

    /** The engine that runs [model]; "" when the server doesn't say. */
    suspend fun backend(config: ServerConfig, model: String): String = detailed(config).find { it.id == model }?.backend.orEmpty()

    /** Loads a model into memory now, so the first reply comes quicker. */
    suspend fun load(config: ServerConfig, name: String) = Api.post(config, "/backend/load", JSONObject().put("model", name).toString())

    /** Frees the memory a model holds; it loads again when next used. */
    suspend fun unload(config: ServerConfig, name: String) = Api.post(config, "/backend/shutdown", JSONObject().put("model", name).toString())

    /** A disabled model stays installed but can't be used. */
    suspend fun setEnabled(config: ServerConfig, name: String, on: Boolean) =
        Api.put(config, Api.path("/models/toggle-state", name) + if (on) "/enable" else "/disable")

    /** A pinned model is never unloaded to make room for another. */
    suspend fun setPinned(config: ServerConfig, name: String, on: Boolean) =
        Api.put(config, Api.path("/models/toggle-pinned", name) + if (on) "/pin" else "/unpin")

    /** Reads the model files on the server again, after changes made outside LocalAI. */
    suspend fun reloadAll(config: ServerConfig) = Api.post(config, "/models/reload")

    suspend fun gallery(config: ServerConfig): List<GalleryModel> =
        Json.objects(JSONArray(Api.get(config, "/models/available"))).map { json ->
            GalleryModel(
                id = json.optJSONObject("gallery")?.optString("name").orEmpty() + "@" + json.getString("name"),
                name = json.getString("name"),
                description = json.optString("description").trim(),
                size = json.optString("size"),
                installed = json.optBoolean("installed"),
            )
        }

    /** Asks the server to install a gallery model; it is then one of the [jobs]. */
    suspend fun install(config: ServerConfig, id: String) = Api.post(config, Api.path("/api/models/install", id))

    /** Asks the server to remove a model and its files; it is then one of the [jobs]. */
    suspend fun remove(config: ServerConfig, name: String) = Api.post(config, Api.path("/api/models/delete", name))

    /** What the server installs or removes now (models and the engines they need), and what failed. Finished ones are gone from it. */
    suspend fun jobs(config: ServerConfig): List<ModelJob> =
        Json.objects(JSONObject(Api.get(config, "/api/operations")).optJSONArray("operations")).filterNot { it.optBoolean("isAddon") || it.optBoolean("isPlugin") }.map {
            ModelJob(
                it.getString("jobID"), it.optString("id"), it.optString("name"), it.optBoolean("isDeletion"), it.optBoolean("isQueued"),
                it.optInt("progress"), it.optLong("currentBytes"), it.optLong("totalBytes"), it.optString("error"), it.optBoolean("cancellable"),
            )
        }

    /** Stops a running [job], or takes a failed one off the list. */
    suspend fun end(config: ServerConfig, job: ModelJob) =
        Api.post(config, Api.path("/api/operations", job.id) + if (job.error.isEmpty()) "/cancel" else "/dismiss")
}
