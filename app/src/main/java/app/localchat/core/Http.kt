package app.localchat.core

import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * The app's only network code: requests to the one server of [config]. Every URL is its address plus
 * a path, names in a path are encoded (see [path]) and redirects are never followed, so no request
 * can reach another host. Requests run, and their answers are read, off the main thread; one that is
 * no longer wanted is closed at once. Nothing is ever sent twice.
 */
data class Http(val config: ServerConfig) {

    suspend fun get(path: String): JSONObject = call("GET", path, read = ::json)

    /** For the few addresses that answer with a bare list of objects. */
    suspend fun list(path: String): List<JSONObject> = call("GET", path) { JSONArray(it.bufferedReader().readText()).objects() }

    suspend fun post(path: String, body: JSONObject = JSONObject()): JSONObject = call("POST", path, Body.Json(body), read = ::json)

    /** With [version], the change is refused (409) when what is there is no longer that version. */
    suspend fun put(path: String, body: JSONObject, version: Long? = null): JSONObject = call("PUT", path, Body.Json(body, version), read = ::json)

    suspend fun patch(path: String, body: JSONObject): JSONObject = call("PATCH", path, Body.Json(body), read = ::json)

    suspend fun delete(path: String, body: JSONObject? = null): JSONObject = call("DELETE", path, body?.let { Body.Json(it) }, read = ::json)

    /** Sends [files] in the field [field] of a form, with its other [fields]. */
    suspend fun form(path: String, field: String, files: List<Upload>, fields: Map<String, String> = emptyMap()): JSONObject =
        call("POST", path, Body.Form(fields, files.map { field to it }), read = ::json)

    /**
     * Sends [body] and gives what [read] makes of the answer; any status but success is a
     * [ServerError]. The server may stay silent for [patience] milliseconds.
     */
    suspend fun <T> call(method: String, path: String, body: Body? = null, patience: Int = 120_000, read: (InputStream) -> T): T = withContext(Dispatchers.IO) {
        val base = Route.choose(config)
        try {
            ask(open(base, method, path, patience), body, read)
        } catch (nobody: Unreached) {
            // Nothing was sent yet, so the server's other address may be tried.
            val other = Route.other(config, base) ?: throw nobody.why
            try { ask(open(other, method, path, patience), body, read) } catch (again: Unreached) { throw again.why }
        }
    }

    private suspend fun <T> ask(connection: HttpURLConnection, body: Body?, read: (InputStream) -> T): T =
        whileWanted(connection) {
            body?.let { connection.prepare(it) }
            if (config.away.isNotBlank()) try { connection.connect() } catch (failure: IOException) { throw Unreached(failure) }
            body?.let { connection.outputStream.use(it::write) }
            if (connection.responseCode !in 200..299) {
                throw ServerError(connection.responseCode, connection.errorStream?.use { it.start(ERROR_BYTES).decodeToString() }.orEmpty())
            }
            connection.inputStream.use(read)
        }

    /** No connection was made; [why] is what went wrong. */
    private class Unreached(val why: IOException) : IOException(why)

    /**
     * The server-sent events at [path], for as long as they are collected: [Signal.Open] once
     * connected, then each event. A link that stays silent for three heartbeats has dropped, which
     * is an IOException.
     */
    fun events(path: String): Flow<Signal> = channelFlow {
        call("GET", path, patience = SILENT_MS) { answer ->
            trySend(Signal.Open)
            var id = ""
            val data = StringBuilder()
            answer.bufferedReader().lineSequence().forEach { line ->
                when {
                    line.startsWith("id:") -> id = line.drop(3).trim()
                    line.startsWith("data:") -> data.append(if (data.isEmpty()) "" else "\n").append(line.drop(5).trim())
                    line.isEmpty() -> {
                        if (data.isNotEmpty()) trySend(Signal.Event(id, data.toString()))
                        id = "" // an id belongs to its own event only
                        data.clear()
                    }
                }
            }
        }
    }.buffer(Channel.UNLIMITED)

    /** The full address of [path] on this server; an address that would lead anywhere else is refused. */
    fun url(path: String): URL = url(Route.now(config), path)

    private fun url(base: String, path: String) = URL(base + path).also {
        require(it.protocol == "http" || it.protocol == "https") { tr("Server address must start with http:// or https://") }
        require(it.authority == URL(base).authority) { tr("Only addresses on your server can be used") }
    }

    /** Runs [work] and closes [connection] after it, or the moment it is cancelled: a blocked read or write notices nothing else. */
    private suspend fun <T> whileWanted(connection: HttpURLConnection, work: () -> T): T = coroutineScope {
        val closer = launch(start = CoroutineStart.UNDISPATCHED) { try { awaitCancellation() } finally { connection.disconnect() } }
        try {
            work()
        } catch (failure: IOException) {
            ensureActive() // closed because it is no longer wanted: that is no failure
            throw failure
        } finally {
            closer.cancel()
        }
    }

    private fun open(base: String, method: String, path: String, patience: Int) = (url(base, path).openConnection() as HttpURLConnection).apply {
        requestMethod = method
        instanceFollowRedirects = false
        useCaches = false
        connectTimeout = 15_000
        readTimeout = patience
        if (config.apiKey.isNotBlank()) setRequestProperty("Authorization", "Bearer ${config.apiKey}")
        // Last, so a proxy header can replace any of the above (Authorization included).
        config.extraHeaders().forEach { (name, value) -> setRequestProperty(name, value) }
    }

    private fun HttpURLConnection.prepare(body: Body) {
        doOutput = true
        if (body.streamed) setChunkedStreamingMode(0)
        body.headers.forEach { (name, value) -> setRequestProperty(name, value) }
    }

    private fun json(answer: InputStream) = answer.bufferedReader().readText().let { if (it.isBlank()) JSONObject() else JSONObject(it) }

    companion object {
        /** The patience for whole files. */
        const val LONG = 600_000
        private const val SILENT_MS = 45_000
        private const val ERROR_BYTES = 10_000

        /** A path from a fixed [base] and [names] chosen by people or the server, each encoded as one path segment. */
        fun path(base: String, vararg names: String) = base + names.joinToString("") { "/" + encode(it) }

        /** [path] with the [values] that aren't null as its query. */
        fun query(path: String, vararg values: Pair<String, Any?>) =
            values.filter { it.second != null }.joinToString("&") { (name, value) -> "$name=${encode(value.toString())}" }.let { if (it.isEmpty()) path else "$path?$it" }

        /** [text] made safe for one path segment or query value. */
        fun encode(text: String): String = URLEncoder.encode(text, "UTF-8").replace("+", "%20")
    }
}

/** What an event stream says: [Open] once connected, each [Event], and [Down] when a connection that is made again (see [live]) was lost. */
sealed interface Signal {
    data object Open : Signal

    /** [id] is what to resume after, "" when the event has none. */
    data class Event(val id: String, val data: String) : Signal

    data class Down(val why: IOException) : Signal
}

/** What a request sends. A [streamed] body never sits in memory as a whole. */
sealed class Body(val headers: Map<String, String>, val streamed: Boolean) {
    abstract fun write(out: OutputStream)

    /** A JSONObject or a JSONArray; with [version], see [Http.put]. */
    class Json(private val json: Any, version: Long? = null) :
        Body(mapOf("Content-Type" to "application/json") + version?.let { mapOf("If-Match" to "\"$it\"") }.orEmpty(), streamed = false) {
        override fun write(out: OutputStream) = out.write(json.toString().toByteArray())
    }

    class Text(private val text: String, mime: String) : Body(mapOf("Content-Type" to mime), streamed = false) {
        override fun write(out: OutputStream) = out.write(text.toByteArray())
    }

    class File(private val file: Upload) : Body(mapOf("Content-Type" to "application/octet-stream"), streamed = true) {
        override fun write(out: OutputStream) = file.copyTo(out)
    }

    /** A multipart form: the [fields] as text, then each of [files] with the name of its field. */
    class Form(private val fields: Map<String, String>, private val files: List<Pair<String, Upload>>, private val boundary: String = "----localchat" + System.nanoTime()) :
        Body(mapOf("Content-Type" to "multipart/form-data; boundary=$boundary"), streamed = true) {

        override fun write(out: OutputStream) {
            fields.forEach { (name, value) -> out.part("name=\"${name.quoted()}\"") { write(value.toByteArray()) } }
            files.forEach { (field, file) ->
                out.part("name=\"${field.quoted()}\"; filename=\"${file.name.quoted()}\"\r\nContent-Type: ${file.mime.quoted()}") { file.copyTo(this) }
            }
            out.write("--$boundary--\r\n".toByteArray())
        }

        private fun OutputStream.part(about: String, content: OutputStream.() -> Unit) {
            write("--$boundary\r\nContent-Disposition: form-data; $about\r\n\r\n".toByteArray())
            content()
            write("\r\n".toByteArray())
        }

        /** Without what would end the quotes or the line: a file's name comes from other apps. */
        private fun String.quoted() = filterNot { it == '"' || it.isISOControl() }
    }

    protected fun Upload.copyTo(out: OutputStream) {
        open().use { it.copyTo(out) }
    }
}
