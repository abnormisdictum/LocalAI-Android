package app.localchat

import kotlinx.coroutines.delay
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

    /** Installs a gallery model and waits for the job, reporting progress from 0 to 100. */
    suspend fun install(config: ServerConfig, id: String, progress: (Double) -> Unit) =
        follow(config, Api.post(config, "/models/apply", JSONObject().put("id", id).toString()), progress)

    suspend fun remove(config: ServerConfig, name: String) =
        follow(config, Api.post(config, Api.path("/models/delete", name)), {})

    /** Polls a gallery job until it ends; a failed job becomes an exception with the server's message. */
    private suspend fun follow(config: ServerConfig, response: String, progress: (Double) -> Unit) {
        val job = Api.path("/models/jobs", JSONObject(response).getString("uuid"))
        while (true) {
            val status = JSONObject(Api.get(config, job))
            progress(status.optDouble("progress", 0.0))
            status.optString("error").takeIf { it.isNotBlank() && it != "null" }?.let { error(it) }
            if (status.optBoolean("processed")) return
            delay(1_000)
        }
    }
}
