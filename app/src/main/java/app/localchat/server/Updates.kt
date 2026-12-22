package app.localchat.server

import androidx.compose.foundation.lazy.items
import app.localchat.browser.await
import app.localchat.core.Http
import app.localchat.core.objects
import app.localchat.core.optional
import app.localchat.core.text
import app.localchat.core.tr
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

/** Something with a newer version: an engine or a model. [key] is what the server calls it, "kind:name". */
data class Update(val key: String, val name: String, val detail: String, val model: Boolean, val ready: Boolean)

/** How far one part of a [Run] is. */
data class Step(val key: String, val name: String, val phase: String, val progress: Int, val error: String, val message: String, val cancellable: Boolean) {
    val going get() = phase == "queued" || phase == "running"
    val shown
        get() = when (phase) {
            "queued" -> tr("Waiting its turn")
            "running" -> if (progress > 0) tr("Updating · {}%", progress) else message.ifEmpty { tr("Updating") }
            "updated" -> tr("Done")
            "rolled_back" -> tr("Didn't work, so the old version is back") + error.let { if (it.isEmpty()) "" else ": $it" }
            "cancelled" -> tr("Stopped")
            "skipped" -> tr("Skipped")
            "unconfirmed" -> tr("Finished, but the server couldn't check it")
            else -> tr("Failed: {}", error.ifEmpty { message })
        }
}

/** Updates that were started together. */
data class Run(val id: String, val going: Boolean, val steps: List<Step>)

/** An engine the server has; the [builtIn] ones can't be removed. */
data class Engine(val name: String, val about: String, val builtIn: Boolean)

/** One kind of files the server can clean up: how much it is, and whether cleaning is switched on in its settings. */
data class Heap(val kind: String, val bytes: Long, val count: Int, val on: Boolean) {
    val title
        get() = when (kind) {
            "models" -> tr("Unused models")
            "outputs" -> tr("Generated files")
            else -> tr("Leftovers of downloads")
        }
}

/** What a cleaning would delete ([names], some of [count]) and how much that frees. */
data class Cleaning(val heap: Heap, val names: List<String>, val count: Int, val bytes: Long)

/** New versions, engines and storage of the server; for administrators. Everything runs there, also when the app is closed. */
object Updates {
    private const val RUNS = "/api/updates/runs"

    /** What has a newer version, from the server's own last check; [check] looks again first. */
    suspend fun list(http: Http, check: Boolean = false): List<Update> = coroutineScope {
        val engines = async { ask(http, "/api/backends/updates", check) }
        val models = async { ask(http, "/api/models/updates", check) }
        engines.await().map {
            Update(it.text("kind") + ":" + it.text("name"), it.text("name"), tr("Engine") + " · " + if (it.text("state") == "drift") tr("not the same everywhere in the cluster") else tr("new version ready"), model = false, ready = true)
        } + models.await().filter { it.text("state") in setOf("update-available", "edited", "failed") }.map {
            val state = it.text("state")
            Update("model:" + it.text("name"), it.text("name"), when {
                state == "edited" -> tr("You changed its settings: update it on the web page")
                state == "failed" -> tr("The last update failed: {}", it.text("error"))
                it.optBoolean("configOnly") -> tr("Model settings only")
                else -> tr("Model · new files ready")
            }, model = true, ready = state != "edited")
        }
    }

    private suspend fun ask(http: Http, path: String, check: Boolean) = optional(JSONObject()) { if (check) http.post("$path/check") else http.get(path) }.objects("items")

    /** What updating [keys] would do besides, in words; "" when nothing. */
    suspend fun risks(http: Http, keys: Collection<String>): String {
        val risks = http.post("$RUNS/preview", JSONObject().put("items", refs(keys))).objects("items").flatMap { it.objects("risk") }.map { it.text("code") }.toSet()
        return listOfNotNull(
            tr("Models that use these stop for a moment.").takeIf { "stops_models" in risks },
            tr("Every machine of the cluster is updated.").takeIf { "cluster" in risks },
            tr("Stored data is changed to a new form.").takeIf { "migrates_data" in risks },
        ).joinToString(" ")
    }

    suspend fun start(http: Http, keys: Collection<String>) = http.post(RUNS, JSONObject().put("items", refs(keys)).put("source", "manual"))

    private fun refs(keys: Collection<String>) = JSONArray(keys.map { JSONObject().put("kind", it.substringBefore(':')).put("name", it.substringAfter(':')) })

    /** The last few runs, newest first. */
    suspend fun runs(http: Http): List<Run> = optional(JSONObject()) { http.get(Http.query(RUNS, "limit" to 3)) }.objects("runs").map { run ->
        Run(run.text("id"), run.text("state") == "running", run.objects("items").map {
            Step(it.text("key"), it.text("title").ifEmpty { it.text("name") }, it.text("phase"), it.optInt("progress"), it.text("error"), it.text("message"), it.optBoolean("cancellable"))
        })
    }

    /** Stops what hasn't begun of [run], and [step] alone when it is given. */
    suspend fun stop(http: Http, run: Run, step: Step? = null) = http.post(Http.path(RUNS, run.id) + (step?.let { Http.path("/items", it.key) }.orEmpty()) + "/cancel")

    suspend fun retry(http: Http, run: Run) = http.post(Http.path(RUNS, run.id) + "/retry")

    suspend fun engines(http: Http): List<Engine> = http.list("/backends").map {
        val about = it.optJSONObject("Metadata")
        Engine(it.text("Name"), about?.text("version").orEmpty(), it.optBoolean("IsSystem"))
    }.sortedBy { it.name.lowercase() }

    suspend fun remove(http: Http, engine: String) = http.post(Http.path("/api/backends/system/delete", engine))

    suspend fun storage(http: Http): List<Heap> = http.get("/api/storage").objects("categories").filter { it.optBoolean("available", true) }.map { heap(it) }

    private fun heap(json: JSONObject) = Heap(json.text("category"), json.optLong("used_bytes"), json.optInt("item_count"), json.optBoolean("enabled"))

    /** What cleaning [heap] would delete; with [now] it is deleted. */
    suspend fun clean(http: Http, heap: Heap, now: Boolean = false): Cleaning =
        http.post("/api/storage/reclaim", JSONObject().put("category", heap.kind).put("dry_run", !now)).let { plan ->
            Cleaning(heap, plan.objects("evict").map { it.text("id") }, plan.optInt("evict_total"), plan.optLong("bytes_freed"))
        }
}
