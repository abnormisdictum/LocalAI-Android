package app.localchat

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * The app's only network code. Every URL is built from the configured server address,
 * and redirects are never followed, so no request can reach any other host.
 */
object Api {

    fun models(config: ServerConfig): List<String> = open(config, "models").withResponse { Json.modelIds(it.readText()) }

    fun chat(config: ServerConfig, messages: List<Message>): Flow<String> = flow {
        val connection = open(config, "chat/completions").apply {
            requestMethod = "POST"
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
        }
        // Closing the socket is what makes "stop" take effect at once, even mid-read.
        currentCoroutineContext().job.invokeOnCompletion { connection.disconnect() }
        connection.outputStream.use { it.write(Json.chatRequest(config.model, messages).toByteArray()) }
        connection.withResponse { reader ->
            reader.lineSequence()
                .mapNotNull(::sseData)
                .takeWhile { it != "[DONE]" }
                .mapNotNull(Json::deltaText)
                .forEach { emit(it) }
        }
    }.flowOn(Dispatchers.IO)

    /** Rejects anything that is not an http(s) address before a connection is made. */
    fun endpoint(baseUrl: String, path: String): URL =
        URL("${baseUrl.trim().trimEnd('/')}/v1/$path").also {
            require(it.protocol == "http" || it.protocol == "https") { "Server address must start with http:// or https://" }
        }

    private fun open(config: ServerConfig, path: String) =
        (endpoint(config.baseUrl, path).openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = false
            useCaches = false
            connectTimeout = 15_000
            readTimeout = 300_000
            config.apiKey.takeIf { it.isNotBlank() }?.let { setRequestProperty("Authorization", "Bearer $it") }
        }

    /** Runs [read] on a successful response body, turns any other status into an error, and always disconnects. */
    private inline fun <T> HttpURLConnection.withResponse(read: (java.io.BufferedReader) -> T): T = try {
        if (responseCode !in 200..299) throw IOException("Server replied $responseCode: ${errorText()}")
        inputStream.bufferedReader().use(read)
    } finally {
        disconnect()
    }

    private fun HttpURLConnection.errorText() = errorStream?.bufferedReader()?.use { it.readText().take(300) }.orEmpty()

    /** The payload of a server-sent-events "data:" line, or null for any other line. */
    private fun sseData(line: String) = line.takeIf { it.startsWith("data:") }?.removePrefix("data:")?.trim()
}
