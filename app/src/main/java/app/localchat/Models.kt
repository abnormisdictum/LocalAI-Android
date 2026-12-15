package app.localchat

import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject

/** A model the server's galleries offer. id is "gallery@name", the form install expects. */
data class GalleryModel(val id: String, val name: String, val description: String, val size: String, val installed: Boolean)

/** Model management: what is installed, what the galleries offer, install and remove. */
object Models {

    suspend fun installed(config: ServerConfig): List<String> =
        Json.objects(JSONObject(Api.get(config, "/v1/models")).getJSONArray("data")).map { it.getString("id") }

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
        follow(config, Api.post(config, "/models/delete/${Api.segment(name)}"), {})

    /** Polls a gallery job until it ends; a failed job becomes an exception with the server's message. */
    private suspend fun follow(config: ServerConfig, response: String, progress: (Double) -> Unit) {
        val job = "/models/jobs/" + JSONObject(response).getString("uuid")
        while (true) {
            val status = JSONObject(Api.get(config, job))
            progress(status.optDouble("progress", 0.0))
            status.optString("error").takeIf { it.isNotBlank() && it != "null" }?.let { error(it) }
            if (status.optBoolean("processed")) return
            delay(1_000)
        }
    }
}
