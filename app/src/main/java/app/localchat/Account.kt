package app.localchat

import org.json.JSONObject

/** Who is signed in. */
data class Profile(val name: String, val email: String, val role: String, val provider: String)

/** One of your API keys: only its start is ever shown again after it is made. */
data class ApiKey(val id: String, val name: String, val prefix: String, val created: String, val lastUsed: String, val disabled: Boolean)

/** Your own account on the server (/api/auth/...): name, password and API keys. */
object Account {

    /** The signed-in user, or null when the server has no accounts or nobody is signed in. */
    suspend fun profile(config: ServerConfig): Profile? =
        JSONObject(Api.get(config, "/api/auth/status")).optJSONObject("user")?.let {
            Profile(it.optString("name"), it.optString("email"), it.optString("role"), it.optString("provider"))
        }

    suspend fun rename(config: ServerConfig, name: String) = Api.put(config, "/api/auth/profile", JSONObject().put("name", name).toString())

    suspend fun changePassword(config: ServerConfig, current: String, new: String) = Api.put(
        config, "/api/auth/password",
        JSONObject().put("current_password", current).put("new_password", new).put("acknowledge_weak_password", false).toString(),
    )

    suspend fun keys(config: ServerConfig) = Json.objects(JSONObject(Api.get(config, "/api/auth/api-keys")).optJSONArray("keys")).map {
        ApiKey(it.getString("id"), it.optString("name"), it.optString("keyPrefix"), it.optString("createdAt"), it.optString("lastUsed").takeUnless { t -> t == "null" }.orEmpty(), it.optBoolean("disabled"))
    }

    /** Makes a key that lasts [expiresIn] (30d, 90d or 1y; empty for the server's default) and returns it: the only time it is shown. */
    suspend fun createKey(config: ServerConfig, name: String, expiresIn: String): String =
        JSONObject(Api.post(config, "/api/auth/api-keys", JSONObject().put("name", name).put("expiresIn", expiresIn.takeIf(String::isNotBlank)).toString())).getString("key")

    suspend fun revokeKey(config: ServerConfig, key: ApiKey) = Api.delete(config, "/api/auth/api-keys/${Api.segment(key.id)}")
}
