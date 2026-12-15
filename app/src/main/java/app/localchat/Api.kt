package app.localchat

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.job
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * The app's only network code. Every URL is built from the configured server address,
 * and redirects are never followed, so no request can reach any other host.
 */
object Api {

    suspend fun get(config: ServerConfig, path: String) = call(config, "GET", path)

    suspend fun post(config: ServerConfig, path: String, json: String = "{}") = call(config, "POST", path, json)

    suspend fun put(config: ServerConfig, path: String, json: String) = call(config, "PUT", path, json)

    suspend fun delete(config: ServerConfig, path: String, json: String? = null) = call(config, "DELETE", path, json)

    /** PATCH is sent as is: Android's HttpURLConnection supports it (the desktop JDK's does not). */
    suspend fun patch(config: ServerConfig, path: String, json: String) = call(config, "PATCH", path, json)

    /** Sends one file as multipart/form-data field "file". */
    suspend fun upload(config: ServerConfig, path: String, fileName: String, content: InputStream): String =
        withContext(Dispatchers.IO) {
            val boundary = "----localchat" + System.nanoTime()
            open(config, "POST", path).apply {
                doOutput = true
                setChunkedStreamingMode(0)
                setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
                outputStream.use { out ->
                    out.write("--$boundary\r\nContent-Disposition: form-data; name=\"file\"; filename=\"${fileName.replace("\"", "")}\"\r\nContent-Type: application/octet-stream\r\n\r\n".toByteArray())
                    content.use { it.copyTo(out) }
                    out.write("\r\n--$boundary--\r\n".toByteArray())
                }
            }.withResponse(BufferedReader::readText)
        }

    /** Server-sent events from [path], each with its id ("" when it has none). [onOpen] runs once the stream is connected. */
    fun events(config: ServerConfig, path: String, onOpen: suspend () -> Unit): Flow<ServerEvent> = flow {
        val connection = open(config, "GET", path, readTimeout = 0) // stays open between turns
        // Closing the socket is what ends the stream at once when it is no longer wanted.
        currentCoroutineContext().job.invokeOnCompletion { connection.disconnect() }
        connection.withResponse { reader ->
            onOpen()
            var id = ""
            reader.lineSequence().forEach { line ->
                when {
                    line.startsWith("id:") -> id = line.removePrefix("id:").trim()
                    line.startsWith("data:") -> emit(ServerEvent(id, line.removePrefix("data:").trim()))
                    line.isEmpty() -> id = "" // an id belongs to its own event only
                }
            }
        }
    }.flowOn(Dispatchers.IO)

    /** Rejects anything that is not an http(s) address before a connection is made. */
    fun endpoint(baseUrl: String, path: String): URL =
        URL(baseUrl.trim().trimEnd('/') + path).also {
            require(it.protocol == "http" || it.protocol == "https") { "Server address must start with http:// or https://" }
        }

    /** Makes a name safe to use as one segment of a URL path. */
    fun segment(name: String): String = URLEncoder.encode(name, "UTF-8").replace("+", "%20")

    /** A file from the server (such as its logo), up to [limit] bytes. */
    suspend fun bytes(config: ServerConfig, path: String, limit: Int = 5 shl 20): ByteArray = withContext(Dispatchers.IO) {
        open(config, "GET", path).run {
            try {
                if (responseCode !in 200..299) throw ServerError(responseCode, "")
                inputStream.use { input ->
                    ByteArrayOutputStream().also { out ->
                        val buffer = ByteArray(8192)
                        generateSequence { input.read(buffer).takeIf { it >= 0 } }.forEach { read ->
                            out.write(buffer, 0, read)
                            check(out.size() <= limit) { "File too large" }
                        }
                    }.toByteArray()
                }
            } finally {
                disconnect()
            }
        }
    }

    /** One request and its whole response body. */
    private suspend fun call(config: ServerConfig, method: String, path: String, json: String? = null): String =
        withContext(Dispatchers.IO) {
            open(config, method, path).apply { json?.let { write(it) } }.withResponse(BufferedReader::readText)
        }

    private fun open(config: ServerConfig, method: String, path: String, readTimeout: Int = 120_000) =
        (endpoint(config.baseUrl, path).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            instanceFollowRedirects = false
            useCaches = false
            connectTimeout = 15_000
            this.readTimeout = readTimeout
            config.apiKey.takeIf { it.isNotBlank() }?.let { setRequestProperty("Authorization", "Bearer $it") }
            // Set last, so a proxy header can replace any of the above (such as Authorization).
            config.extraHeaders().forEach { (name, value) -> setRequestProperty(name, value) }
        }

    private fun HttpURLConnection.write(json: String) {
        doOutput = true
        setRequestProperty("Content-Type", "application/json")
        outputStream.use { it.write(json.toByteArray()) }
    }

    /** Runs [read] on a successful response body, turns any other status into an error, and always disconnects. */
    private inline fun <T> HttpURLConnection.withResponse(read: (BufferedReader) -> T): T = try {
        if (responseCode !in 200..299) throw ServerError(responseCode, errorText())
        inputStream.bufferedReader().use(read)
    } finally {
        disconnect()
    }

    private fun HttpURLConnection.errorText() = errorStream?.bufferedReader()?.use { it.readText().take(300) }.orEmpty()
}

/** One server-sent event: its [id] (for resuming after it) and its JSON [data]. */
data class ServerEvent(val id: String, val data: String)

/** A reply outside 200 to 299, with the server's status [code] and the start of its error text. */
class ServerError(val code: Int, detail: String) : IOException("Server replied $code: $detail")
