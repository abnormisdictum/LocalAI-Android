package app.localchat

/**
 * Where the app talks to. Nothing else is ever contacted.
 * [headers] are extra request headers, one "Name: value" per line, for a reverse proxy in front of LocalAI.
 */
data class ServerConfig(val baseUrl: String, val apiKey: String, val model: String, val headers: String = "")

/** The [ServerConfig.headers] lines as name/value pairs; a line without "Name:" is ignored. */
fun ServerConfig.extraHeaders(): List<Pair<String, String>> = headers.lines()
    .filter { ':' in it }
    .map { it.substringBefore(':').trim() to it.substringAfter(':').trim() }
    .filter { (name, _) -> name.isNotEmpty() && name.none(Char::isWhitespace) }
