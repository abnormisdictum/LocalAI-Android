package app.localchat.server

import app.localchat.core.Http
import app.localchat.core.objects
import app.localchat.core.text
import app.localchat.core.texts
import app.localchat.core.tr
import app.localchat.core.whole
import app.localchat.files.what
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNot
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

/** What someone may use of a kind: everything, or only the [chosen] when it is [limited]. */
data class Allowed(val limited: Boolean, val chosen: List<String>) {
    fun json(field: String): JSONObject = JSONObject().put("enabled", limited).put(field, JSONArray(chosen))
}

/** How much of [model] ("" for all) someone may use in each [window], and what they used in this one. */
data class Limit(val id: String, val model: String, val tokens: Long?, val requests: Long?, val window: String, val usedTokens: Long, val usedRequests: Long)

/** Someone with an account on the server. [may] are the features they can use; [set] those an administrator decided, the rest follow the server's defaults. */
data class Person(
    val id: String, val name: String, val email: String, val admin: Boolean, val status: String, val since: String, val seen: String,
    val may: Map<String, Boolean>, val set: Map<String, Boolean>, val models: Allowed, val addons: Allowed, val limits: List<Limit>,
) {
    val waits get() = status == "pending"
    val off get() = status == "disabled"
}

/** Something that can be allowed: [key] is what the server calls it. */
data class Feature(val key: String, val label: String)

/** What there is to allow: features by group, models and add-ons (id to title). */
class Offers(val features: List<Pair<String, List<Feature>>>, val models: List<String>, val addons: Map<String, String>)

/** An open invitation; [start] is how its code begins, all the server still knows of it. */
data class Invite(val id: String, val start: String, val until: String)

/** Accounts on the server, invitations and what each person may use; for administrators of a server with accounts. */
object People {
    private const val USERS = "/api/auth/admin/users"
    private const val INVITES = "/api/auth/admin/invites"

    suspend fun list(http: Http): List<Person> = http.get(USERS).objects("users").map(::person)

    private fun person(json: JSONObject) = Person(
        json.text("id"), json.text("name").ifEmpty { json.text("email") }, json.text("email"), json.text("role") == "admin", json.text("status"),
        json.text("createdAt"), json.text("lastActiveAt"), json.switches("permissions"), json.switches("explicit_permissions"),
        json.allowed("allowed_models", "models"), json.allowed("allowed_addons", "addons"),
        json.objects("quotas").map {
            Limit(it.text("id"), it.text("model"), it.whole("max_total_tokens"), it.whole("max_requests"), it.text("window"), it.optLong("current_total_tokens"), it.optLong("current_requests"))
        },
    )

    private fun JSONObject.switches(name: String) = optJSONObject(name)?.let { map -> map.keys().asSequence().filterNot(map::isNull).associateWith(map::optBoolean) }.orEmpty()

    private fun JSONObject.allowed(name: String, field: String) = optJSONObject(name).let { Allowed(it?.optBoolean("enabled") == true, it?.texts(field).orEmpty()) }

    suspend fun offers(http: Http): Offers = http.get("/api/auth/admin/features").let { json ->
        fun group(name: String) = json.objects(name).map { Feature(it.text("key"), it.text("label")) }
        Offers(
            listOf(tr("Working with it") to group("agent_features"), tr("Making things") to group("general_features"), tr("Through a key") to group("api_features")).filter { it.second.isNotEmpty() },
            json.texts("models"), json.objects("addons").associate { it.text("id") to it.text("title").ifEmpty { it.text("name").ifEmpty { it.text("id") } } },
        )
    }

    /** Lets someone in ([on]), or keeps them out; their things stay. */
    suspend fun let(http: Http, id: String, on: Boolean) = put(http, id, "/status", JSONObject().put("status", if (on) "active" else "disabled"))

    suspend fun setAdmin(http: Http, id: String, on: Boolean) = put(http, id, "/role", JSONObject().put("role", if (on) "admin" else "user"))

    /** What an administrator decided, as a whole: the server puts it in place of what was there. */
    suspend fun setFeatures(http: Http, id: String, set: Map<String, Boolean>) = put(http, id, "/permissions", JSONObject(set))

    suspend fun setModels(http: Http, id: String, models: Allowed) = put(http, id, "/models", models.json("models"))

    suspend fun setAddons(http: Http, id: String, addons: Allowed) = put(http, id, "/addons", addons.json("addons"))

    /** Limits [model] ("" for all) to [tokens] in each [window], in place of its limit so far. */
    suspend fun limit(http: Http, id: String, model: String, tokens: Long, window: String) =
        put(http, id, "/quotas", JSONObject().put("model", model).put("max_total_tokens", tokens).put("window", window))

    suspend fun unlimit(http: Http, id: String, limit: Limit) = http.delete(Http.path(USERS, id) + Http.path("/quotas", limit.id))

    /** Refuses someone, or deletes their account with all that is theirs. */
    suspend fun remove(http: Http, id: String) = http.delete(Http.path(USERS, id))

    private suspend fun put(http: Http, id: String, what: String, body: JSONObject) = http.put(Http.path(USERS, id) + what, body)

    /** Those that nobody used yet and still work. */
    suspend fun invites(http: Http): List<Invite> = http.get(INVITES).objects("invites").filter { it.isNull("usedAt") }.map { Invite(it.text("id"), it.text("codePrefix"), it.text("expiresAt")) }

    /** Makes an invitation for [days] and gives its link; with [email] the server also sends it, when it can send mail. */
    suspend fun invite(http: Http, email: String, days: Int): String =
        http.url(Http.path("/invite", http.post(INVITES, JSONObject().put("expiresInHours", days * 24).put("email", email.trim())).getString("code"))).toString()

    suspend fun cancel(http: Http, invite: Invite) = http.delete(Http.path(INVITES, invite.id))
}
