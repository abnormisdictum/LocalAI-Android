package app.localchat.server

import app.localchat.core.Http
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import org.json.JSONObject

/** One runtime setting of the server: value is a Boolean, a Number or a String. */
data class Setting(val key: String, val value: Any)

/** The server's runtime settings (/api/settings, administrators only), shown as simple switches and fields. */
object ServerSettings {

    /** The plain settings; nested groups and lists are left to the server's own tools. */
    suspend fun load(http: Http): List<Setting> = http.get("/api/settings").let { json ->
        json.keys().asSequence().sorted()
            .map { Setting(it, json.get(it)) }
            .filter { it.value is Boolean || it.value is Number || it.value is String }
            .toList()
    }

    /** Sends only the changed settings; the server leaves every other one as it is. */
    suspend fun save(http: Http, changed: List<Setting>) =
        http.post("/api/settings", JSONObject(changed.associate { it.key to it.value }))
}
