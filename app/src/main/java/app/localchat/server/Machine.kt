package app.localchat.server

import androidx.compose.foundation.layout.size
import app.localchat.browser.await
import app.localchat.core.Http
import app.localchat.core.objects
import app.localchat.core.optional
import app.localchat.core.text
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.filter

/** Room of one kind: how much is [used] of [total], in bytes. */
data class Room(val used: Long, val total: Long) {
    val free get() = (total - used).coerceAtLeast(0)
    val part get() = if (total > 0) used.toFloat() / total else 0f
}

/** The last day's requests: how many, how many of them failed, and how long the slowest twentieth took at least. */
data class Day(val requests: Int, val failed: Int, val slowest: Long) {
    val failedPart get() = if (requests > 0) failed * 100.0 / requests else 0.0
}

/** The server at a glance. [day] is null when the server doesn't watch its requests. */
data class Machine(
    val memory: Room,
    val onGpu: Boolean,
    val disk: Room?,
    val loaded: List<String>,
    val day: Day?,
    val newcomers: List<Person>,
    val failures: List<ModelJob>,
    val nodes: List<Node>,
) {
    /** How many things wait for an administrator. */
    val waiting get() = newcomers.size + failures.size + nodes.size

    companion object {
        suspend fun of(http: Http): Machine = coroutineScope {
            val loaded = async { Models.loaded(http) }
            val day = async { optional(null) { http.get("/api/traces/summary") }?.let { Day(it.optInt("total"), it.optInt("errors"), it.optLong("p95_ms")) }?.takeIf { it.requests > 0 } }
            val people = async { optional(emptyList()) { People.list(http) }.filter(Person::waits) }
            val jobs = async { optional(emptyList()) { Models.jobs(http) }.filter { it.error.isNotEmpty() } }
            val nodes = async { Cluster.nodes(http).orEmpty().filter(Node::waits) }
            val resources = http.get("/api/resources")
            val memory = resources.optJSONObject("aggregate")
            Machine(
                Room(memory?.optLong("used_memory") ?: 0, memory?.optLong("total_memory") ?: 0),
                resources.text("type") == "gpu" || resources.objects("gpus").isNotEmpty(),
                resources.optJSONObject("disk")?.let { Room(it.optLong("total") - it.optLong("available"), it.optLong("total")) },
                loaded.await(), day.await(), people.await(), jobs.await(), nodes.await(),
            )
        }
    }
}
