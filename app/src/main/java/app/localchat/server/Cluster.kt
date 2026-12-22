package app.localchat.server

import app.localchat.core.Http
import app.localchat.core.ServerError
import app.localchat.core.models
import app.localchat.core.objects
import app.localchat.core.text
import app.localchat.core.tr
import app.localchat.files.what
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import org.json.JSONObject

/** A machine of the cluster. */
data class Node(val id: String, val name: String, val address: String, val status: String, val memory: Room, val onGpu: Boolean) {
    val waits get() = status == "pending"
    val drains get() = status == "draining"
    val shown
        get() = when (status) {
            "healthy" -> tr("Healthy")
            "pending" -> tr("Wants to join")
            "draining" -> tr("Draining")
            "offline" -> tr("Offline")
            "registering" -> tr("Joining")
            else -> tr("In trouble")
        }
}

/** Where a model runs in the cluster: how many copies there are at least and at most, and on machines of which labels ([where], as the server gave it). */
data class Placement(val model: String, val least: Int, val most: Int, val everywhere: Boolean, val where: String = "") {
    val shown
        get() = when {
            everywhere -> tr("On every machine")
            most == 0 -> tr("At least {}, more when busy", least)
            least == most -> if (least == 1) tr("One copy") else tr("{} copies", least)
            else -> tr("{} to {} copies", least, most)
        }
}

/** A phone, a computer or another server that may reach this one from anywhere. */
data class Device(val id: String, val name: String, val kind: String, val owner: String, val online: Boolean)

/** A link that pairs one device, until [until]. */
data class Pairing(val link: String, val until: String)

/** Whether this server can be reached by paired devices, and which those are. */
data class Sharing(val on: Boolean, val running: Boolean, val error: String, val devices: List<Device>)

/** The machines that work together, where models run on them, and the devices that reach the server; for administrators. */
object Cluster {
    private const val NODES = "/api/nodes"
    private const val PEERS = "/api/p2p"

    /** Null when the server works alone. */
    suspend fun nodes(http: Http): List<Node>? = try {
        http.list(NODES).map(::node)
    } catch (refused: ServerError) {
        if (refused.code == 404 || refused.code == 503) null else throw refused
    }

    private fun node(json: JSONObject): Node {
        val onGpu = json.optLong("total_vram") > 0
        val (total, free) = if (onGpu) "total_vram" to "available_vram" else "total_ram" to "available_ram"
        return Node(json.text("id"), json.text("name"), json.text("address"), json.text("status"), Room(json.optLong(total) - json.optLong(free), json.optLong(total)), onGpu)
    }

    /** The models loaded now, by the machine they are on. */
    suspend fun loaded(http: Http): Map<String, List<String>> = http.list("$NODES/models").groupBy({ it.text("node_id") }, { it.text("model_name") })

    suspend fun approve(http: Http, id: String) = turn(http, id, "approve")

    /** Lets a machine finish what it does and take nothing new. */
    suspend fun drain(http: Http, id: String) = turn(http, id, "drain")

    suspend fun resume(http: Http, id: String) = turn(http, id, "resume")

    private suspend fun turn(http: Http, id: String, what: String) = http.post(Http.path(NODES, id, what))

    suspend fun remove(http: Http, id: String) = http.delete(Http.path(NODES, id))

    /** What the engines on [node] wrote, by model. */
    suspend fun log(http: Http, node: String, model: String) = Activity.lines(http.list(Http.path(NODES, node, "backend-logs", model)))

    suspend fun placements(http: Http): List<Placement> = http.list("$NODES/scheduling").map { Placement(it.text("model_name"), it.optInt("min_replicas"), it.optInt("max_replicas"), it.optBoolean("spread_all"), it.text("node_selector")) }

    suspend fun place(http: Http, placement: Placement) = http.post(
        "$NODES/scheduling",
        JSONObject().put("model_name", placement.model).put("min_replicas", placement.least).put("max_replicas", placement.most).put("spread_all", placement.everywhere)
            .apply { if (placement.where.isNotEmpty()) put("node_selector", JSONObject(placement.where)) },
    )

    suspend fun unplace(http: Http, model: String) = http.delete(Http.path("$NODES/scheduling", model))

    suspend fun sharing(http: Http): Sharing {
        val status = http.get("$PEERS/status")
        val on = status.text("mode") == "share"
        val devices = if (on) http.get("$PEERS/devices").objects("devices") else emptyList()
        return Sharing(on, status.optBoolean("running"), status.text("error"), devices.map { Device(it.text("id"), it.text("label").ifEmpty { tr("Without a name") }, it.text("kind"), it.text("owner_name"), it.optBoolean("online")) })
    }

    suspend fun share(http: Http, on: Boolean) = ServerSettings.save(http, listOf(Setting("p2p_mode", if (on) "share" else "off")))

    /** Makes a link that pairs one device in the next ten minutes: a phone or computer of one's own, or another LocalAI [server]. */
    suspend fun pair(http: Http, name: String, server: Boolean): Pairing = http.post(
        "$PEERS/invites",
        JSONObject().put("kind", if (server) "remote" else "device").put("label", name).put("ttl_seconds", 600).put("relays", "auto").apply { if (server) put("all_models", true) },
    ).let { Pairing(it.text("link"), it.text("expires_at")) }

    suspend fun unpair(http: Http, device: Device) = http.delete(Http.path("$PEERS/devices", device.id))
}
