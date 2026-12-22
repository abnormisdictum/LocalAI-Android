package app.localchat.core

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.localchat.Access
import app.localchat.Branding
import app.localchat.ServerConfig
import app.localchat.ServerError
import app.localchat.optional
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException

/**
 * One server, reached with one key: the way to it ([http]) and what it says about itself. Another
 * address, key or proxy is another Server. What works with this one runs in its [scope], so [close]
 * ends all of it and nothing of an old server can reach the screen.
 */
class Server(config: ServerConfig) : AutoCloseable {
    val http = Http(config)
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    var access by mutableStateOf(Access.FULL); private set
    var branding by mutableStateOf(Branding()); private set

    /** The names of the models that are installed. */
    var models by mutableStateOf(emptyList<String>()); private set

    /** Reads all of it at the same time. A server in trouble is a failure, and leaves what was known. */
    suspend fun load() = coroutineScope {
        val branding = async { http.branding() }
        val access = async { http.access() }
        val models = async { http.models() }
        branding.await()?.let { this@Server.branding = it }
        this@Server.access = access.await()
        this@Server.models = models.await()
    }

    override fun close() = scope.cancel()
}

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
