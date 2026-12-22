package app.localchat

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * The app's only network code. Every URL is the configured server address plus a path, names in a
 * path are always encoded (see [path]), and redirects are never followed, so no request can reach
 * any other host.
 */
object Api {

    suspend fun get(config: ServerConfig, path: String) = text(config, "GET", path)

    suspend fun post(config: ServerConfig, path: String, json: String = "{}") = text(config, "POST", path, json)

    /** With [version], the change is refused (409) when what is there is no longer that version. */
    suspend fun put(config: ServerConfig, path: String, json: String = "{}", version: Long? = null) = text(config, "PUT", path, json, version)

    /** Android's HttpURLConnection sends PATCH as is (the desktop JDK's does not). */
    suspend fun patch(config: ServerConfig, path: String, json: String) = text(config, "PATCH", path, json)

    suspend fun delete(config: ServerConfig, path: String, json: String? = null) = text(config, "DELETE", path, json)

    /** A file from the server (such as its logo), refused when larger than [limit] bytes. */
    suspend fun bytes(config: ServerConfig, path: String, limit: Int = 5 shl 20): ByteArray =
        withContext(Dispatchers.IO) { open(config, "GET", path).withResponse { it.readAtMost(limit) } }

    /** Sends [json] and returns the reply's bytes (such as speech), refused when larger than [limit] bytes. */
    suspend fun postBytes(config: ServerConfig, path: String, json: String, limit: Int = 50 shl 20): ByteArray =
        withContext(Dispatchers.IO) { open(config, "POST", path).apply { send(json) }.withResponse { it.readAtMost(limit) } }

    /** The first [count] bytes of a file from the server, or all of a shorter one. */
    suspend fun start(config: ServerConfig, path: String, count: Int): ByteArray = withContext(Dispatchers.IO) {
        open(config, "GET", path).withResponse { body ->
            val start = ByteArray(count)
            var got = 0
            while (got < count) got += body.read(start, got, count - got).takeIf { it > 0 } ?: break
            start.copyOf(got)
        }
    }

    /** Sends [file] as it is, streamed, to be what is at [path]. */
    suspend fun putFile(config: ServerConfig, path: String, file: Upload): String = withContext(Dispatchers.IO) {
        open(config, "PUT", path, readTimeout = 600_000).apply {
            doOutput = true
            setChunkedStreamingMode(0)
            setRequestProperty("Content-Type", "application/octet-stream")
            outputStream.use { out -> file.open().use { it.copyTo(out) } }
        }.withResponse { it.bufferedReader().readText() }
    }

    /** Saves a file from the server to [target], which is opened once the server gives it; streamed, and refused when larger than [limit] bytes. */
    suspend fun download(config: ServerConfig, path: String, limit: Long, target: () -> OutputStream): Unit = withContext(Dispatchers.IO) {
        open(config, "GET", path, readTimeout = 600_000).withResponse { body ->
            target().use { out ->
                val buffer = ByteArray(1 shl 16)
                var total = 0L
                generateSequence { body.read(buffer).takeIf { it >= 0 } }.forEach { count ->
                    ensureActive() // no longer wanted
                    total += count
                    check(total <= limit) { "File too large" }
                    out.write(buffer, 0, count)
                }
            }
        }
    }

    /**
     * Sends a multipart/form-data form: the [fields] as text, then each of [files] under the field
     * [fileField]. Files are streamed, so a large video never sits in memory.
     */
    suspend fun form(config: ServerConfig, path: String, fileField: String, files: List<Upload>, fields: Map<String, String> = emptyMap()): String =
        withContext(Dispatchers.IO) {
            val boundary = "----localchat" + System.nanoTime()
            open(config, "POST", path).apply {
                doOutput = true
                setChunkedStreamingMode(0)
                setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
                outputStream.use { out ->
                    fields.forEach { (name, value) -> out.write("--$boundary\r\n${disposition(name)}\r\n\r\n$value\r\n".toByteArray()) }
                    files.forEach { file ->
                        out.write("--$boundary\r\n${disposition(fileField)}; filename=\"${file.name.replace("\"", "")}\"\r\nContent-Type: ${file.mime}\r\n\r\n".toByteArray())
                        file.open().use { it.copyTo(out) }
                        out.write("\r\n".toByteArray())
                    }
                    out.write("--$boundary--\r\n".toByteArray())
                }
            }.withResponse { it.bufferedReader().readText() }
        }

    private fun disposition(field: String) = "Content-Disposition: form-data; name=\"$field\""

    /**
     * Server-sent events from [path], for as long as they are collected: first [Sse.Open] once the
     * stream is connected, then each event with its id ("" when it has none). The server sends a
     * heartbeat every 15 s, so a link that stays silent for [SILENT_MS] has dropped (an IOException).
     */
    fun events(config: ServerConfig, path: String): Flow<Sse> = flow {
        val connection = open(config, "GET", path, readTimeout = SILENT_MS)
        coroutineScope {
            // A blocked read doesn't notice that the stream is no longer wanted (the reply is complete,
            // the chat was left): closing the socket the moment that happens ends it.
            val closer = launch { try { awaitCancellation() } finally { connection.disconnect() } }
            try {
                connection.withResponse { body ->
                    emit(Sse.Open)
                    var id = ""
                    body.bufferedReader().lineSequence().forEach { line ->
                        when {
                            line.startsWith("id:") -> id = line.removePrefix("id:").trim()
                            line.startsWith("data:") -> emit(Sse.Event(id, line.removePrefix("data:").trim()))
                            line.isEmpty() -> id = "" // an id belongs to its own event only
                        }
                    }
                }
            } catch (failure: IOException) {
                ensureActive() // closed because it is no longer wanted: that is the end, not a failure
                throw failure
            } finally {
                closer.cancel()
            }
        }
    }.flowOn(Dispatchers.IO)

    /** A path from a fixed [base] and [names] chosen by people or the server, each encoded as one path segment. */
    fun path(base: String, vararg names: String) = base + names.joinToString("") { "/" + encode(it) }

    /** [text] made safe for one path segment or query value. */
    fun encode(text: String): String = URLEncoder.encode(text, "UTF-8").replace("+", "%20")

    /**
     * The server address plus [path]; anything that is not http(s), or a path that would lead to
     * another host (such as one starting with "@"), is refused before a connection is made.
     */
    fun endpoint(baseUrl: String, path: String): URL =
        URL(baseUrl.trim().trimEnd('/') + path).also {
            require(it.protocol == "http" || it.protocol == "https") { "Server address must start with http:// or https://" }
            require(it.authority == URL(baseUrl.trim()).authority) { "Only addresses on your server can be used" }
        }

    private suspend fun text(config: ServerConfig, method: String, path: String, json: String? = null, version: Long? = null): String = withContext(Dispatchers.IO) {
        open(config, method, path).apply { version?.let { setRequestProperty("If-Match", "\"$it\"") }; json?.let { send(it) } }.withResponse { it.bufferedReader().readText() }
    }

    private fun open(config: ServerConfig, method: String, path: String, readTimeout: Int = 120_000) =
        (endpoint(config.baseUrl, path).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            instanceFollowRedirects = false
            useCaches = false
            connectTimeout = 15_000
            this.readTimeout = readTimeout
            config.apiKey.takeIf(String::isNotBlank)?.let { setRequestProperty("Authorization", "Bearer $it") }
            // Last, so a proxy header can replace any of the above (Authorization included).
            config.extraHeaders().forEach { (name, value) -> setRequestProperty(name, value) }
        }

    private fun HttpURLConnection.send(json: String) {
        doOutput = true
        setRequestProperty("Content-Type", "application/json")
        outputStream.use { it.write(json.toByteArray()) }
    }

    /** Runs [read] on a successful response body, turns any other status into a [ServerError], and always disconnects. */
    private inline fun <T> HttpURLConnection.withResponse(read: (InputStream) -> T): T = try {
        if (responseCode !in 200..299) throw ServerError(responseCode, errorStream?.bufferedReader()?.use { it.readText().take(10_000) }.orEmpty())
        inputStream.use(read)
    } finally {
        disconnect()
    }

    private fun InputStream.readAtMost(limit: Int): ByteArray = ByteArrayOutputStream().also { out ->
        val buffer = ByteArray(8192)
        generateSequence { read(buffer).takeIf { it >= 0 } }.forEach { count ->
            out.write(buffer, 0, count)
            check(out.size() <= limit) { "File too large" }
        }
    }.toByteArray()
}

/** A file to send: its [name], its type, its [size] in bytes (0 when unknown) and how to read it. */
class Upload(val name: String, val mime: String = "application/octet-stream", val size: Long = 0, val open: () -> InputStream)

/** What an event stream gives: [Open] once connected, then each [Event] with its [Event.id] (for resuming after it) and its JSON [Event.data]. */
sealed interface Sse {
    data object Open : Sse

    data class Event(val id: String, val data: String) : Sse
}

/** How long an event stream may stay silent before it counts as dropped: three missed heartbeats. */
const val SILENT_MS = 45_000

