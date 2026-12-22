package app.localchat.server

import androidx.compose.material3.Text
import androidx.compose.runtime.key
import app.localchat.browser.await
import app.localchat.core.Body
import app.localchat.core.Http
import app.localchat.core.changes
import app.localchat.core.objects
import app.localchat.core.optional
import app.localchat.core.text
import app.localchat.core.texts
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

/** One setting a model can have. [path] is where it is in the model's settings, such as "parameters.temperature". */
data class Option(val path: String, val label: String, val about: String, val section: String, val type: String, val choices: Map<String, String>, val advanced: Boolean) {
    /** Whether it can be set in a field here; lists of objects and the like are left to the raw settings. */
    val simple get() = type in setOf("string", "int", "float", "bool", "[]string")
}

/** A group of models of which the next takes over when one fails: whether [model] is the one in use. */
data class Chain(val name: String, val active: String, val targets: List<String>)

/** Everything about one installed model. [held] is null when its version can't be held. */
class ModelDetails(val model: InstalledModel, val config: JSONObject, val memory: Long, val fits: Boolean, val held: Boolean?, val names: List<String>, val chains: List<Chain>) {

    /** What [option] is set to; null when the model leaves it to the server. */
    fun value(option: Option): Any? = option.path.split('.').fold(config as Any?) { at, key -> (at as? JSONObject)?.opt(key) }.takeUnless { it == JSONObject.NULL }

    companion object {
        suspend fun of(http: Http, name: String): ModelDetails? = coroutineScope {
            val config = async { optional(JSONObject()) { http.get(Http.path("/api/models/config-json", name)) } }
            val room = async { optional(0L) { http.get("/api/resources").optJSONObject("aggregate")?.optLong("total_memory") ?: 0 } }
            val need = async { optional(0L) { http.post("/api/models/vram-estimate", JSONObject().put("model", name)).optLong("vram_bytes") } }
            val held = async { optional(null) { http.get("/api/models/updates").objects("items").find { it.text("name") == name }?.let { it.optBoolean("held") || it.text("state") == "held" } } }
            val names = async { optional(emptyList()) { http.list("/api/aliases").filter { it.text("target") == name }.map { it.text("name") } } }
            val chains = async { optional(emptyList()) { chains(http) }.filter { name in it.targets } }
            val model = Models.detailed(http).find { it.id == name } ?: return@coroutineScope null
            ModelDetails(model, config.await(), need.await(), room.await() == 0L || need.await() <= room.await(), held.await(), names.await(), chains.await())
        }

        private suspend fun chains(http: Http) = http.get("/api/failover").objects("chains").map { Chain(it.text("chain"), it.text("active"), it.objects("targets").map { target -> target.text("target") }) }

        /** Every setting a model can have, with the server's own words for it. */
        suspend fun options(http: Http): List<Option> = http.get("/api/models/config-metadata?section=all").let { json ->
            val sections = json.objects("sections").associate { it.text("id") to it.text("label") }
            json.objects("fields").sortedBy { it.optInt("order") }.map {
                Option(
                    it.text("path"), it.text("label"), it.text("description"), sections[it.text("section")] ?: it.text("section"), it.text("ui_type"),
                    it.objects("options").associate { choice -> choice.text("value") to choice.text("label") }, it.optBoolean("advanced"),
                )
            }.filter { it.path != "name" }
        }

        /** Sets [changes] (by path) and leaves everything else as it is. The model loads anew when next used. */
        suspend fun set(http: Http, name: String, changes: Map<String, Any>) = http.patch(Http.path("/api/models/config-json", name), nested(changes))

        /** [changes] by path as the tree the server merges into its own. */
        fun nested(changes: Map<String, Any>): JSONObject = JSONObject().apply {
            changes.forEach { (path, value) ->
                val keys = path.split('.')
                keys.dropLast(1).fold(this) { at, key -> at.optJSONObject(key) ?: JSONObject().also { at.put(key, it) } }.put(keys.last(), if (value is List<*>) JSONArray(value) else value)
            }
        }

        /** [text] as what [option] holds; null when it can't be that. */
        fun typed(option: Option, text: String): Any? = when (option.type) {
            "int" -> text.trim().toLongOrNull()
            "float" -> text.trim().toDoubleOrNull()?.takeIf(Double::isFinite)
            "[]string" -> text.lines().map(String::trim).filter(String::isNotEmpty)
            else -> text
        }

        /** The value of an [option] as text for a field. */
        fun shown(value: Any?): String = when (value) {
            null -> ""
            is JSONArray -> value.texts().joinToString("\n")
            is List<*> -> value.joinToString("\n")
            else -> value.toString()
        }

        /** Never offers a newer version of [name] while it is [on]. */
        suspend fun hold(http: Http, name: String, on: Boolean) = http.put(Http.path("/api/models", name) + "/hold", JSONObject().put("hold", on))

        /** Makes [name] another name of the model [target]. */
        suspend fun call(http: Http, target: String, name: String) = http.post("/models/import", JSONObject().put("name", name).put("alias", target))

        /** Makes the model [name], which answers with the first of [targets] that works. */
        suspend fun chain(http: Http, name: String, targets: List<String>) =
            http.post("/models/import", JSONObject().put("name", name).put("failover", JSONObject().put("targets", JSONArray(targets.map { JSONObject().put("model", it) }))))

        /** The model's settings as LocalAI keeps them, in YAML. */
        suspend fun raw(http: Http, name: String): String = http.get(Http.path("/api/models/edit", name)).text("config")

        suspend fun setRaw(http: Http, name: String, yaml: String) = http.call("POST", Http.path("/models/edit", name), Body.Text(yaml, "application/x-yaml")) {}
    }
}
