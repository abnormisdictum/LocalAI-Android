package app.localchat.routing

import app.localchat.core.Http
import app.localchat.core.objects
import app.localchat.core.text
import app.localchat.core.texts
import app.localchat.server.ModelDetails
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

/** One of a router's choices: messages of the kind [label], which [about] explains to it, go to [model]. */
data class Way(val label: String, val about: String, val model: String)

/** A model that hands each message to another one: the first of [ways] that fits, or the [otherwise]. [judge] is the model that tells the kinds apart. */
data class Router(val name: String, val ways: List<Way>, val otherwise: String, val judge: String = "")

/** What a router chose for a message, how sure it was (0 to 1), and whether it remembered that from a message like it. */
data class Choice(val router: String, val model: String, val label: String, val sure: Double, val millis: Long, val remembered: Boolean, val at: String = "")

/** Models that pick a model for each message; for administrators. */
object Routers {
    suspend fun list(http: Http): List<Router> = http.get("/api/router/status").objects("models").map(::router)

    private fun router(json: JSONObject): Router {
        val about = json.objects("policies").associate { it.text("label") to it.text("description") }
        val ways = json.objects("candidates").flatMap { one -> one.texts("labels").map { Way(it, about[it].orEmpty(), one.text("model")) } }
        return Router(json.text("name"), ways, json.text("fallback"))
    }

    /** What picks for [router]; the list doesn't say it. */
    suspend fun judge(http: Http, router: String): String = http.get(Http.path("/api/models/config-json", router)).optJSONObject("router")?.text("classifier_model").orEmpty()

    suspend fun save(http: Http, router: Router, isNew: Boolean) = body(router).let {
        if (isNew) http.post("/models/import", it.put("name", router.name)) else http.patch(Http.path("/api/models/config-json", router.name), it)
    }

    /** What the server keeps for [router]: the kinds with their explanations, and each model with the kinds it takes. */
    fun body(router: Router): JSONObject = ModelDetails.nested(
        mapOf(
            "router.policies" to router.ways.map { JSONObject().put("label", it.label).put("description", it.about) },
            "router.candidates" to router.ways.groupBy(Way::model, Way::label).map { (model, labels) -> JSONObject().put("model", model).put("labels", JSONArray(labels)) },
            "router.fallback" to router.otherwise,
            "router.classifier_model" to router.judge,
        ),
    )

    /** Which model [router] would pick for [message]; no model answers it. */
    suspend fun ask(http: Http, router: String, message: String): Choice = http.post("/api/router/decide", JSONObject().put("router", router).put("input", message)).let {
        Choice(router, it.text("candidate"), if (it.optBoolean("fallback")) "" else it.texts("labels").joinToString(", "), it.optDouble("score", 0.0), it.optLong("latency_ms"), it.optBoolean("cached"))
    }

    suspend fun choices(http: Http): List<Choice> = http.get("/api/router/decisions?limit=100").objects("decisions").map {
        Choice(it.text("router_model"), it.text("served_model"), it.text("label"), it.optDouble("score", 0.0), it.optLong("latency_ms"), it.optBoolean("cached"), it.text("created_at"))
    }
}
