package app.localchat

import org.json.JSONException
import org.json.JSONObject

/**
 * What the signed-in user may do on this server: administrators may do everything; others only the
 * features in [granted]. Features in [off] are switched off on the server for everyone.
 */
data class Access(val admin: Boolean, val granted: Set<String> = emptySet(), val off: Set<String> = emptySet(), val signedIn: Boolean = false) {

    fun can(feature: String) = feature !in off && (admin || feature in granted)

    companion object {
        /** Used until the server answers, and for servers too old to say: everything is shown. */
        val FULL = Access(admin = true)

        /**
         * Reads /api/auth/status (who is signed in, their role and permissions) and /api/features (what
         * runs on the server). A server without user accounts lets every key do everything. One that
         * can't be reached, or has a problem, says nothing about it: that is a failure.
         */
        suspend fun load(config: ServerConfig): Access {
            val status = try {
                JSONObject(Api.get(config, "/api/auth/status"))
            } catch (missing: ServerError) {
                if (missing.code < 500) return FULL else throw missing
            } catch (_: JSONException) {
                return FULL // not LocalAI's answer: a server or a proxy that doesn't know the address
            }
            val user = status.optJSONObject("user")
            val features = runCatching { JSONObject(Api.get(config, "/api/features")) }.getOrNull()
            return Access(
                admin = !status.optBoolean("authEnabled") || user?.optString("role") == "admin",
                granted = user?.optJSONObject("permissions").trueKeys(),
                off = features?.let { json -> json.keys().asSequence().filter { !json.optBoolean(it, true) }.toSet() }.orEmpty(),
                signedIn = status.optBoolean("authEnabled") && user != null,
            )
        }

        private fun JSONObject?.trueKeys() = this?.let { json -> json.keys().asSequence().filter(json::optBoolean).toSet() }.orEmpty()
    }
}
