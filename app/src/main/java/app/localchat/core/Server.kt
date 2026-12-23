package app.localchat.core

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import java.io.IOException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.json.JSONException
import org.json.JSONObject

suspend fun Http.models(): List<String> = get("/v1/models").objects("data").map { it.getString("id") }

/**
 * Who is signed in and what runs on the server. A server without user accounts lets every key do
 * everything, as does one that doesn't know the question; one in trouble says nothing about it,
 * which is a failure.
 */
suspend fun Http.access(): Access {
    val status = try {
        get("/api/auth/status")
    } catch (refused: ServerError) {
        if (refused.code < 500) return Access.FULL else throw refused
    } catch (_: JSONException) {
        return Access.FULL // not LocalAI's answer: a server or a proxy that doesn't know the address
    }
    val features = optional(JSONObject()) { get("/api/features") }
    val accounts = status.optBoolean("authEnabled")
    val user = status.optJSONObject("user")
    return Access(
        admin = !accounts || user?.text("role") == "admin",
        granted = user?.switchedOn("permissions").orEmpty(),
        off = features.keys().asSequence().filterNot { features.optBoolean(it, true) }.toSet(),
        signedIn = accounts && user != null,
        name = user?.text("name").orEmpty(),
    )
}

/** The server's name, logo and colours; null when it doesn't say, which is never worth an error. */
suspend fun Http.branding(): Branding? = harmless {
    val json = get("/api/branding")
    Branding(
        name = json.text("instance_name").ifBlank { "LocalAI" },
        tagline = json.text("instance_tagline"),
        logo = ownPath(json.text("logo_url"))?.let { path -> harmless { call("GET", path) { it.all(LOGO_BYTES) } } },
        accentLight = json.text("accent_light"),
        accentDark = json.text("accent_dark"),
    )
}

/** [link] when it is a path on this server; one that leads anywhere else is never followed. */
fun ownPath(link: String): String? = link.takeIf { it.startsWith("/") && !it.startsWith("//") && '\\' !in it }

private const val LOGO_BYTES = 5 shl 20

/** What [read] gives, or null when the server can't or won't give it. */
private suspend fun <T> harmless(read: suspend () -> T): T? = try {
    read()
} catch (_: IOException) {
    null
} catch (_: JSONException) {
    null
} catch (_: IllegalStateException) { // too large; a cancellation is one too, and goes on
    currentCoroutineContext().ensureActive()
    null
}
