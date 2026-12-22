package app.localchat.settings

import app.localchat.core.Http
import app.localchat.core.objects
import app.localchat.core.text
import org.json.JSONObject

/** Who is signed in. */
data class Profile(val name: String, val email: String, val role: String, val provider: String)

/** One of your API keys: only its start is ever shown again after it is made. */
data class ApiKey(val id: String, val name: String, val prefix: String, val created: String, val lastUsed: String, val disabled: Boolean)

/** Your own account on the server (/api/auth/...): name, password and API keys. */
object Account {
    private const val KEYS = "/api/auth/api-keys"

    /** The signed-in user, or null when the server has no accounts or nobody is signed in. */
    suspend fun profile(http: Http): Profile? =
        http.get("/api/auth/status").optJSONObject("user")?.let {
            Profile(it.text("name"), it.text("email"), it.text("role"), it.text("provider"))
        }

    suspend fun rename(http: Http, name: String) = http.put("/api/auth/profile", JSONObject().put("name", name))

    suspend fun changePassword(http: Http, current: String, new: String) = http.put("/api/auth/password", JSONObject().put("current_password", current).put("new_password", new).put("acknowledge_weak_password", false))

    suspend fun keys(http: Http) = http.get(KEYS).objects("keys").map {
        ApiKey(it.getString("id"), it.text("name"), it.text("keyPrefix"), it.text("createdAt"), it.text("lastUsed").takeUnless { t -> t == "null" }.orEmpty(), it.optBoolean("disabled"))
    }

    /** Makes a key that lasts [expiresIn] (30d, 90d or 1y; empty for the server's default) and returns it: the only time it is shown. */
    suspend fun createKey(http: Http, name: String, expiresIn: String): String =
        http.post(KEYS, JSONObject().put("name", name).put("expiresIn", expiresIn.takeIf(String::isNotBlank))).getString("key")

    suspend fun revokeKey(http: Http, key: ApiKey) = http.delete(Http.path(KEYS, key.id))
}
