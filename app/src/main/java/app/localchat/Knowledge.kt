package app.localchat

import org.json.JSONObject
import java.io.InputStream

/** The server's knowledge base: named collections of documents that chats and agents can search. */
object Knowledge {
    private const val BASE = "/api/collections"

    suspend fun collections(config: ServerConfig) = Json.strings(JSONObject(Api.get(config, BASE)).optJSONArray("collections"))

    suspend fun create(config: ServerConfig, name: String) = Api.post(config, BASE, JSONObject().put("name", name).toString())

    suspend fun delete(config: ServerConfig, name: String) = Api.delete(config, "$BASE/${Api.segment(name)}")

    suspend fun entries(config: ServerConfig, name: String) =
        Json.strings(JSONObject(Api.get(config, "$BASE/${Api.segment(name)}/entries")).optJSONArray("entries"))

    suspend fun upload(config: ServerConfig, name: String, fileName: String, content: InputStream) =
        Api.upload(config, "$BASE/${Api.segment(name)}/upload", fileName, content)

    suspend fun deleteEntry(config: ServerConfig, name: String, entry: String) =
        Api.delete(config, "$BASE/${Api.segment(name)}/entry/delete", JSONObject().put("entry", entry).toString())

    /** The passages that best match [query]. */
    suspend fun search(config: ServerConfig, name: String, query: String) = Json.objects(
        JSONObject(Api.post(config, "$BASE/${Api.segment(name)}/search", JSONObject().put("query", query).put("max_results", 10).toString()))
            .optJSONArray("results"),
    ).map { it.optString("content") }
}
