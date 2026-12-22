package app.localchat.core

import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException
import org.json.JSONObject

/** Turns failures into sentences anyone can act on: the server's own when it gave one. The technical text is added only when asked for. */
object Errors {

    fun describe(error: Throwable, detail: Boolean): String =
        listOfNotNull(plain(error), error.message?.takeIf { detail && it != plain(error) }).joinToString("\n")

    fun plain(error: Throwable): String = when (error) {
        is UnknownHostException -> tr("Can't find the server. Check its address in Settings.")
        is SocketTimeoutException -> tr("The server took too long to answer. Please try again.")
        is ConnectException, is NoRouteToHostException -> tr("Can't reach the server. Check that it is running and that this phone is online.")
        is SSLException -> tr("Couldn't connect securely to the server.")
        // After ConnectException, which is one too: here the connection was made, then dropped.
        is SocketException -> tr("The connection to the server dropped. Check your connection and try again.")
        is ServerError -> when {
            error.code == 400 && "context" in error.message.orEmpty() ->
                tr("This conversation got too long for the model. Start a new chat, or pick a model with a larger context size.")
            error.code == 401 -> tr("The server didn't accept this app. Check the API key in Settings.")
            error.code in 500..599 -> if (error.said.isEmpty()) tr("The server ran into a problem. Please try again.") else tr("The server ran into a problem: {}", error.said)
            error.said.isNotEmpty() -> error.said
            error.code == 403 -> tr("The server didn't accept this app. Check the API key in Settings, or ask an administrator for access.")
            error.code == 404 -> tr("This server doesn't offer that feature. It may need a newer version of LocalAI.")
            else -> tr("The server couldn't do that (error {}).", error.code)
        }
        is BrowserError -> tr("The browser couldn't start. Please try again, and restart the app if it keeps happening.")
        else -> error.message ?: tr("Something went wrong.")
    }
}

/**
 * A reply outside 200 to 299, with the server's status [code] and its [body]. LocalAI explains itself
 * there as {"error": {"message", "type"}} or {"error": "message"}: [said] is that message as a
 * sentence, "" when there is none (a proxy's page, or LocalAI's word for an address it doesn't know),
 * and [type] its name for the kind of error; [json] is all of it.
 */
class ServerError(val code: Int, body: String) : IOException(tr("Server replied {}: {}", code, body.take(300))) {
    val json = runCatching { JSONObject(body) }.getOrNull()
    private val error = json?.optJSONObject("error")

    val type = error?.text("type").orEmpty()

    val said = (error?.text("message") ?: json?.text("error").orEmpty())
        .replace(wrapping, "$1").trim()
        .takeUnless { it == tr("Resource not found") }.orEmpty().take(400)
        .replaceFirstChar(Char::uppercase)
        .let { if (it.isEmpty() || it.last() in ".!?…") it else "$it." }

    private companion object {
        /** How the server's web framework wraps a message: "code=400, message=too long, internal=...". */
        val wrapping = Regex("^code=\\d+, message=(.*?)(, internal=.*)?$", RegexOption.DOT_MATCHES_ALL)
    }
}

/** Reads something the app can do without: [without] when this server doesn't have it or keeps it from this person. */
suspend fun <T> optional(without: T, read: suspend () -> T): T = try {
    read()
} catch (refused: ServerError) {
    if (refused.code in setOf(400, 403, 404, 405, 409, 410)) without else throw refused
}

/** The in-chat browser failed to open; the message is the engine's own technical text. */
class BrowserError(detail: String) : Exception(detail)
