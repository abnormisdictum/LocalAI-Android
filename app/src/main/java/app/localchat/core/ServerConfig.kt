package app.localchat.core

import java.io.InputStream

/**
 * Where the app talks to. Nothing else is ever contacted.
 * [away] is where the same server is reached from outside the home, "" when [baseUrl] works everywhere;
 * [name] is what the person calls it. [headers] are extra request headers, one "Name: value" per line, for a reverse proxy in front of LocalAI.
 */
data class ServerConfig(val baseUrl: String, val apiKey: String, val model: String, val headers: String = "", val away: String = "", val name: String = "") {
    /** What to call it. */
    val label get() = name.ifEmpty { baseUrl.substringAfter("://").trimEnd('/') }

    /** Which server it is, and who uses it, whatever the model, the name and the way there. */
    val place get() = copy(model = "", name = "", away = "")

    /** Without the key and the headers, which are secrets: this may end up in an error's text. */
    override fun toString() = "ServerConfig($baseUrl)"
}

/** The [ServerConfig.headers] lines as name/value pairs; a line without "Name:" is ignored. */
fun ServerConfig.extraHeaders(): List<Pair<String, String>> = headers.lines()
    .filter { ':' in it }
    .map { it.substringBefore(':').trim() to it.substringAfter(':').trim() }
    .filter { (name, _) -> name.isNotEmpty() && name.none(Char::isWhitespace) }

/** A file to send: its [name], its type, its [size] in bytes (0 when unknown) and how to read it. */
class Upload(val name: String, val mime: String = "application/octet-stream", val size: Long = 0, val open: () -> InputStream)
