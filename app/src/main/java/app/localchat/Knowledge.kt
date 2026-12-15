package app.localchat

import org.json.JSONObject
import java.io.InputStream

/** The knowledge page in one read: your collections, those shared with you, and how searching works on this server. */
data class Library(
    val collections: List<String>,
    val shared: List<SharedCollection> = emptyList(),
    val embeddingModel: String = "",
    val embeddingInstalled: Boolean = true,
    val searchMode: String = "",
)

/** Someone else's collection you may use: [name] is its address for every call, [role] is viewer or editor. */
data class SharedCollection(val name: String, val title: String, val owner: String, val role: String)

/** A passage a search found, where it came from, and how well it matched (0 to 1, when the server says). */
data class Passage(val text: String, val source: String, val score: Double?)

/** A web page the server reads into a collection again every [minutes]; [lastUpdate] is empty until it has. */
data class WebSource(val url: String, val minutes: Int, val lastUpdate: String)

/** What the server stored for one document: its text and how many chunks it was cut into. */
data class EntryContent(val text: String, val chunks: Int)

/** The server's knowledge base (/api/collections): collections of documents and web pages that chats and agents search. */
object Knowledge {
    private const val BASE = "/api/collections"

    private fun path(name: String, rest: String = "") = "$BASE/${Api.segment(name)}$rest"

    suspend fun library(config: ServerConfig) = JSONObject(Api.get(config, BASE)).let { json ->
        Library(
            collections = Json.strings(json.optJSONArray("collections")),
            shared = Json.objects(json.optJSONArray("shared")).map {
                SharedCollection(it.getString("name"), it.optString("title").ifBlank { it.getString("name") }, it.optString("owner"), it.optString("role"))
            },
            embeddingModel = json.optString("embedding_model"),
            embeddingInstalled = json.optBoolean("embedding_model_installed", true),
            searchMode = json.optString("search_mode"),
        )
    }

    suspend fun collections(config: ServerConfig) = library(config).collections

    suspend fun create(config: ServerConfig, name: String) = Api.post(config, BASE, JSONObject().put("name", name).toString())

    suspend fun delete(config: ServerConfig, name: String) = Api.delete(config, path(name))

    /** Removes every document of a collection but keeps the collection. */
    suspend fun reset(config: ServerConfig, name: String) = Api.post(config, path(name, "/reset"))

    suspend fun entries(config: ServerConfig, name: String) = Json.strings(JSONObject(Api.get(config, path(name, "/entries"))).optJSONArray("entries"))

    suspend fun content(config: ServerConfig, name: String, entry: String) =
        JSONObject(Api.get(config, path(name, "/entries/${Api.segment(entry)}"))).let { EntryContent(it.optString("content"), it.optInt("chunk_count")) }

    suspend fun upload(config: ServerConfig, name: String, fileName: String, content: InputStream) =
        Api.upload(config, path(name, "/upload"), fileName, content)

    suspend fun deleteEntry(config: ServerConfig, name: String, entry: String) =
        Api.delete(config, path(name, "/entry/delete"), JSONObject().put("entry", entry).toString())

    /** The [count] passages that best match [query]. */
    suspend fun search(config: ServerConfig, name: String, query: String, count: Int = 5) =
        Json.objects(JSONObject(Api.post(config, path(name, "/search"), JSONObject().put("query", query).put("max_results", count).toString())).optJSONArray("results"))
            .map { Passage(it.optString("content").ifBlank { it.optString("text") }, source(it.optJSONObject("metadata")), score(it)) }

    suspend fun sources(config: ServerConfig, name: String) =
        Json.objects(JSONObject(Api.get(config, path(name, "/sources"))).optJSONArray("sources")).map {
            WebSource(it.optString("url"), it.optInt("update_interval"), it.optString("last_update").takeUnless { time -> time.startsWith("0001") }.orEmpty())
        }

    suspend fun addSource(config: ServerConfig, name: String, url: String, minutes: Int) =
        Api.post(config, path(name, "/sources"), JSONObject().put("url", url).put("update_interval", minutes).toString())

    suspend fun removeSource(config: ServerConfig, name: String, url: String) =
        Api.delete(config, path(name, "/sources"), JSONObject().put("url", url).toString())

    private fun source(metadata: JSONObject?) =
        listOf("filename", "file", "source", "url", "title").firstNotNullOfOrNull { key -> metadata?.optString(key)?.takeIf(String::isNotBlank) }.orEmpty()

    private fun score(result: JSONObject) =
        listOf("similarity", "score").firstNotNullOfOrNull { key -> result.optDouble(key).takeUnless(Double::isNaN) }
}
