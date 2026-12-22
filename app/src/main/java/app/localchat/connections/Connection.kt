package app.localchat.connections

import androidx.compose.runtime.key
import app.localchat.core.Http
import app.localchat.core.changes
import app.localchat.core.objects
import app.localchat.core.text
import app.localchat.core.texts
import app.localchat.core.tr
import java.util.Locale
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import org.json.JSONObject

/**
 * A bot or an account on another service that one of the person's agents answers for or uses. The
 * server replaces a connection as a whole when it is saved, so [json] keeps all it said about it.
 */
class Connection(val json: JSONObject) {
    val id get() = json.text("id")
    val name get() = json.text("name")
    val kind get() = json.text("kind")
    val agent get() = json.text("agent_id")
    val on get() = json.optBoolean("enabled")
    val anyone get() = json.optBoolean("accept_any")
    val allow get() = json.texts("allow")
    val trust get() = json.optJSONObject("allow_trust") ?: JSONObject()
    val caps get() = json.texts("caps")
    val paired get() = json.objects("paired").map { Paired(it.text("sender_id"), it.text("expires_at"), it.optBoolean("me")) }
    val hasToken get() = json.optBoolean("has_token")

    /** Its sign-in, for one that has no token: connected, reconnect_needed, not_connected or needs_approval; "" otherwise. */
    val login get() = json.optJSONObject("oauth")?.text("state").orEmpty()
    private val account get() = json.optJSONObject("oauth")?.text("account_label").orEmpty()

    /** How it is now, in a word or two. */
    val state get() = when {
        login == "needs_approval" -> tr("Waits for an administrator")
        login == "reconnect_needed" -> tr("Sign in again")
        login == "not_connected" -> tr("Not signed in")
        !on -> tr("Off")
        json.optBoolean("active") -> tr("Running")
        else -> json.text("reason").ifEmpty { tr("Not running") }
    }

    /** What it is about, for a list: whose account, who answers, or who uses it. */
    fun detail(kind: ConnectionKind?, agents: Map<String, String>) = listOf(
        account.ifEmpty { kind?.title ?: this.kind }, agents[agent].orEmpty(),
        when (val used = json.optInt("used_by", 0)) { 0 -> ""; 1 -> tr("1 agent uses it"); else -> tr("{} agents use it", used) },
    ).filter(String::isNotBlank).joinToString(" · ")

    /** What to send so that it stays as it is but for [changes]. */
    fun with(changes: Map<String, Any?> = emptyMap()): JSONObject = JSONObject().apply {
        KEPT.forEach { key -> json.opt(key)?.let { put(key, it) } }
        changes.forEach { (key, value) -> put(key, value) }
    }

    private companion object {
        /** What the server takes back, by the names it gives it under. */
        val KEPT = listOf(
            "kind", "name", "auth_kind", "agent_id", "enabled", "accept_any", "allow", "allow_trust", "notify_chat", "reply_mode", "conversation", "window_minutes",
            "reply_language", "ui_language", "send_files", "inbound_media", "options", "file_receive_max_bytes", "file_send_max_bytes", "caps", "grants", "resources", "channels", "write_mode", "approval",
        )
    }
}

/** Someone who proved with a code that an account is theirs; [me] when it is the person's own. */
class Paired(val id: String, val until: String, val me: Boolean)

/** A service that connections can be made to. */
class ConnectionKind(json: JSONObject) {
    val id = json.text("kind")
    val title = json.text("localized_title").ifEmpty { json.text("title") }
    val about = json.text("localized_description").ifEmpty { json.text("description") }
    val setup = json.text("localized_setup").ifEmpty { json.text("setup") }
    val senderHint = json.text("sender_hint")

    /** Whether it is an account that agents use, not an app people write in. */
    val account = json.optBoolean("tool_only")
    val needsAgent = !json.optBoolean("agent_optional")
    val signsIn = json.text("auth_kind") == "oauth2"
    val permissions = json.objects("permissions").map { it.text("name") }
}

/** Something a connection may let people do. [sensitive] ones are only for people who paired. */
class Capability(json: JSONObject) {
    val name = json.text("name")
    val title = json.text("localized_title").ifEmpty { json.text("title") }
    val sensitive = json.optBoolean("sensitive")
}

class ConnectionKinds(val kinds: List<ConnectionKind>, val capabilities: List<Capability>)

/** Someone who wrote to a bot. */
class Writer(val id: String, val name: String, val chat: String, val last: String, val allowed: Boolean)

/** Something someone lately did through a bot, or wasn't let do. */
class Attempt(val who: String, val what: String, val at: String)

/** Where a bot sends what is for the person: one of [choices] (chat to name); [now] is the one in use. */
class Notices(val now: String, val choices: List<Pair<String, String>>)

/** The person's connections to other services (/api/chats/connectors). */
object Connections {
    private const val BASE = "/api/chats/connectors"

    private fun path(id: String, vararg more: String) = Http.path(BASE, id, *more)

    suspend fun list(http: Http) = http.get(BASE).objects("connectors").map(::Connection)

    suspend fun get(http: Http, id: String) = Connection(http.get(path(id)))

    /** The services that can be connected; their words come in the person's language where the server has it. */
    suspend fun kinds(http: Http) = http.get(Http.query("$BASE/kinds", "lang" to Locale.getDefault().toLanguageTag())).let { json ->
        ConnectionKinds(json.objects("kinds").map(::ConnectionKind), json.objects("capabilities").map(::Capability))
    }

    suspend fun create(http: Http, kind: ConnectionKind, name: String, token: String, agent: String) = Connection(
        http.post(BASE, JSONObject().put("kind", kind.id).put("name", name).put("agent_id", agent).put("enabled", true).put("auth_kind", if (kind.signsIn) "oauth2" else "token").putOpt("token", token.ifEmpty { null })),
    )

    suspend fun save(http: Http, connection: Connection, changes: Map<String, Any?>) = Connection(http.put(path(connection.id), connection.with(changes)))

    suspend fun turn(http: Http, id: String, on: Boolean) = http.post(path(id, if (on) "enable" else "disable"))

    suspend fun delete(http: Http, id: String) = http.delete(path(id))

    /** Asks the service who the bot is: its name there. */
    suspend fun test(http: Http, id: String) = http.post(path(id, "test")).text("bot_username")

    suspend fun writers(http: Http, id: String) = http.get(path(id, "senders")).objects("senders").map { Writer(it.text("id"), it.text("name").ifEmpty { it.text("id") }, it.text("chat_name"), it.text("last"), it.optBoolean("allowed")) }

    suspend fun allow(http: Http, id: String, writer: String) = http.post(path(id, "senders", writer, "allow"))

    /** A code for someone to send to the bot; it works once, for ten minutes. */
    suspend fun pair(http: Http, id: String) = http.post(path(id, "pairing")).text("code")

    suspend fun setMe(http: Http, id: String, sender: String, me: Boolean) = http.put(path(id, "paired", sender), JSONObject().put("me", me))

    suspend fun unpair(http: Http, id: String, sender: String) = http.delete(path(id, "paired", sender))

    /** The latest things people did, or weren't let do, with the server's words for them. */
    suspend fun attempts(http: Http, id: String, titles: Map<String, String>) = http.get(Http.query(path(id, "access"), "lang" to Locale.getDefault().toLanguageTag())).objects("recent").map { event ->
        val what = titles[event.text("capability")] ?: event.text("tool").ifEmpty { event.text("capability") }
        val why = event.text("localized_message").ifEmpty { event.text("message") }
        Attempt(event.text("sender_name").ifEmpty { tr("Someone") }, if (event.optBoolean("allowed")) tr("{}: allowed", what) else listOf(tr("{}: refused", what), why).filter(String::isNotBlank).joinToString(". "), event.text("at"))
    }

    suspend fun notices(http: Http, id: String) = http.get(path(id, "notify")).let { json ->
        Notices(json.text("notify_chat").ifEmpty { json.text("using_chat") }, json.objects("choices").map { it.text("chat") to it.text("name").ifEmpty { it.text("chat") } })
    }

    suspend fun tellHere(http: Http, id: String, chat: String) = http.put(path(id, "notify"), JSONObject().put("chat", chat))
}
