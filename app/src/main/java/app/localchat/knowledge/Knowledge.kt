package app.localchat.knowledge

import app.localchat.core.Http
import app.localchat.core.Upload
import app.localchat.core.objects
import app.localchat.core.text
import app.localchat.core.texts
import org.json.JSONObject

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

    private fun path(name: String, rest: String = "") = Http.path(BASE, name) + rest

    suspend fun library(http: Http) = http.get(BASE).let { json ->
        Library(
            collections = json.texts("collections"),
            shared = json.objects("shared").map {
                SharedCollection(it.getString("name"), it.text("title").ifBlank { it.getString("name") }, it.text("owner"), it.text("role"))
            },
            embeddingModel = json.text("embedding_model"),
            embeddingInstalled = json.optBoolean("embedding_model_installed", true),
            searchMode = json.text("search_mode"),
        )
    }

    suspend fun collections(http: Http) = library(http).collections

    suspend fun create(http: Http, name: String) = http.post(BASE, JSONObject().put("name", name))

    suspend fun delete(http: Http, name: String) = http.delete(path(name))

    /** Removes every document of a collection but keeps the collection. */
    suspend fun reset(http: Http, name: String) = http.post(path(name, "/reset"))

    suspend fun entries(http: Http, name: String) = http.get(path(name, "/entries")).texts("entries")

    suspend fun content(http: Http, name: String, entry: String) =
        http.get(Http.path(path(name, "/entries"), entry)).let { EntryContent(it.text("content"), it.optInt("chunk_count")) }

    suspend fun upload(http: Http, name: String, file: Upload) = http.form(path(name, "/upload"), "file", listOf(file))

    suspend fun deleteEntry(http: Http, name: String, entry: String) =
        http.delete(path(name, "/entry/delete"), JSONObject().put("entry", entry))

    /** The [count] passages that best match [query]. */
    suspend fun search(http: Http, name: String, query: String, count: Int = 5) =
        http.post(path(name, "/search"), JSONObject().put("query", query).put("max_results", count)).objects("results")
            .map { Passage(it.text("content").ifBlank { it.text("text") }, source(it.optJSONObject("metadata")), score(it)) }

    suspend fun sources(http: Http, name: String) =
        http.get(path(name, "/sources")).objects("sources").map {
            WebSource(it.text("url"), it.optInt("update_interval"), it.text("last_update").takeUnless { time -> time.startsWith("0001") }.orEmpty())
        }

    suspend fun addSource(http: Http, name: String, url: String, minutes: Int) =
        http.post(path(name, "/sources"), JSONObject().put("url", url).put("update_interval", minutes))

    suspend fun removeSource(http: Http, name: String, url: String) =
        http.delete(path(name, "/sources"), JSONObject().put("url", url))

    private fun source(metadata: JSONObject?) =
        listOf("filename", "file", "source", "url", "title").firstNotNullOfOrNull { key -> metadata?.text(key)?.takeIf(String::isNotBlank) }.orEmpty()

    private fun score(result: JSONObject) =
        listOf("similarity", "score").firstNotNullOfOrNull { key -> result.optDouble(key).takeUnless(Double::isNaN) }
}
