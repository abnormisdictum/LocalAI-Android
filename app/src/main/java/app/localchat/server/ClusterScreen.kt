package app.localchat.server

import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Article
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.createBitmap
import app.localchat.automations.moment
import app.localchat.core.Http
import app.localchat.core.Page
import app.localchat.core.Place
import app.localchat.core.models
import app.localchat.core.text
import app.localchat.phone.Shared
import app.localchat.ui.Buttons
import app.localchat.ui.DeleteButton
import app.localchat.ui.Field
import app.localchat.ui.Hint
import app.localchat.ui.Item
import app.localchat.ui.ListHeader
import app.localchat.ui.MainButton
import app.localchat.ui.Meter
import app.localchat.ui.NumberField
import app.localchat.ui.OneOf
import app.localchat.ui.Picker
import app.localchat.ui.Section
import app.localchat.ui.SideButton
import app.localchat.ui.Stack
import app.localchat.ui.Status
import app.localchat.ui.SwitchRow
import app.localchat.ui.Tabs
import app.localchat.ui.Tray
import app.localchat.ui.WhileSeen
import app.localchat.ui.amount
import app.localchat.ui.rememberCopy
import app.localchat.ui.rememberRemote
import com.google.zxing.BarcodeFormat
import com.google.zxing.WriterException
import com.google.zxing.qrcode.QRCodeWriter
import kotlin.coroutines.resume
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map

private const val PACE_MS = 5_000L

/** The machines that work together, which models run where, and the devices that reach this server from anywhere. */
@Composable
fun ClusterScreen(http: Http, onOpen: (Page) -> Unit, onBack: () -> Unit) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    Section("Cluster", onBack) {
        Tabs(tab, "Machines", "Placement", "Sharing") { tab = it }
        when (tab) {
            0 -> Machines(http, onOpen)
            1 -> Placements(http)
            else -> Shared(http)
        }
    }
}

@Composable
private fun Alone() = Hint("This server works alone. Setting up several machines is done where LocalAI is installed; they show here then.")

@Composable
private fun Machines(http: Http, onOpen: (Page) -> Unit) {
    val remote = rememberRemote { Cluster.nodes(http)?.let { nodes -> nodes to if (nodes.isEmpty()) emptyMap() else Cluster.loaded(http) } to true }
    WhileSeen(remote, { PACE_MS }) { if (remote.data?.first != null) remote.renew() }
    Status(remote)
    Stack {
        if (remote.data == null) return@Stack
        val (nodes, loaded) = remote.data?.first ?: return@Stack Alone()
        if (nodes.isEmpty()) Hint("No machine has joined yet.")
        nodes.forEach { node ->
            val models = loaded[node.id].orEmpty()
            Tray(node.name) {
                Text(listOf(node.shown, when (models.size) { 0 -> ""; 1 -> "1 model"; else -> "${models.size} models" }).filter(String::isNotEmpty).joinToString(" · "))
                if (node.memory.total > 0) Meter(if (node.onGpu) "GPU memory" else "Memory", "${amount(node.memory.used)} of ${amount(node.memory.total)}", node.memory.part)
                if (node.drains) Hint("Finishes what it does and takes nothing new.")
                Buttons {
                    if (node.waits) MainButton("Approve", Icons.Outlined.Check) { remote.act { Cluster.approve(http, node.id) } }
                    else if (node.drains) SideButton("Resume", Icons.Outlined.PlayArrow) { remote.act { Cluster.resume(http, node.id) } }
                    else SideButton("Drain", Icons.Outlined.Pause) { remote.act { Cluster.drain(http, node.id) } }
                    models.forEach { model -> SideButton("Log of $model", Icons.AutoMirrored.Outlined.Article) { onOpen(Page(Place.NODE_LOG, node.id, model)) } }
                    DeleteButton(node.name) { remote.act { Cluster.remove(http, node.id) } }
                }
            }
        }
    }
}

/** What the engine of a model wrote on one machine. */
@Composable
fun NodeLogScreen(http: Http, node: String, model: String, onBack: () -> Unit) {
    val remote = rememberRemote { Cluster.log(http, node, model) }
    Section("Log of $model", onBack, remote) { remote.data?.let { Stack { if (it.isEmpty()) Hint("Its engine has written nothing yet.") else Log(it) } } }
}

@Composable
private fun Placements(http: Http) {
    val remote = rememberRemote { Cluster.nodes(http)?.let { Cluster.placements(http) to http.models() } to true }
    var editing by remember { mutableStateOf<Placement?>(null) }
    Status(remote)
    Stack {
        if (remote.data == null) return@Stack
        val (places, models) = remote.data?.first ?: return@Stack Alone()
        Hint("A model without a rule runs where there is room.")
        places.forEach { place ->
            Item(place.model, Icons.Outlined.Memory, place.shown, onClick = { editing = place }) { DeleteButton("the rule for ${place.model}") { remote.act { Cluster.unplace(http, place.model) } } }
        }
        val rest = models - places.map(Placement::model).toSet()
        val now = editing ?: return@Stack Unit.also { if (rest.isNotEmpty()) TextButton(onClick = { editing = Placement(rest.first(), 1, 1, false) }) { Text("Add a rule") } }
        Tray("Where it runs") {
            if (places.none { it.model == now.model }) Picker("Model", Icons.Outlined.Memory, now.model, rest.associateWith { it }) { editing = now.copy(model = it) } else Text(now.model)
            SwitchRow("On every machine", "", on = now.everywhere) { editing = now.copy(everywhere = it, least = if (it) 0 else 1, most = if (it) 0 else 1) }
            if (!now.everywhere) {
                NumberField("Copies at least", now.least) { editing = now.copy(least = it ?: 0) }
                NumberField("Copies at most (0: no limit)", now.most) { editing = now.copy(most = it ?: 0) }
            }
            Buttons {
                MainButton("Save", Icons.Outlined.Save, enabled = now.most == 0 || now.most >= now.least) { remote.act { Cluster.place(http, now); editing = null } }
                TextButton(onClick = { editing = null }) { Text("Cancel") }
            }
        }
    }
}

@Composable
private fun Shared(http: Http) {
    val remote = rememberRemote { Cluster.sharing(http) }
    var pairing by remember { mutableStateOf<Pairing?>(null) }
    var naming by rememberSaveable { mutableStateOf(false) }
    WhileSeen(remote, { PACE_MS }) { if (remote.data != null) remote.renew() }
    Status(remote)
    Stack {
        val sharing = remote.data ?: return@Stack
        Tray {
            SwitchRow("Share this server", "Phones and other LocalAI servers you pair can reach it from anywhere.", Icons.Outlined.Share, sharing.on) { on -> remote.act { Cluster.share(http, on) } }
            if (sharing.error.isNotEmpty()) Text(sharing.error, color = MaterialTheme.colorScheme.error)
        }
        if (!sharing.on) return@Stack
        val pair = pairing
        when {
            pair != null -> PairingCard(pair) { pairing = null }
            naming -> NewPairing(enabled = sharing.running && !remote.busy) { name, server -> remote.act { pairing = Cluster.pair(http, name, server); naming = false } }
            else -> Item("Pair a device", Icons.Outlined.QrCode2, "Shows a QR code for 10 minutes", onClick = { naming = true })
        }
        ListHeader(when (sharing.devices.size) { 0 -> "No paired devices"; 1 -> "1 paired device"; else -> "${sharing.devices.size} paired devices" })
        sharing.devices.forEach { device ->
            Item(device.name, if (device.kind == "remote") Icons.Outlined.Dns else Icons.Outlined.Devices, listOf(if (device.online) "Connected" else "Not connected", device.owner).filter(String::isNotEmpty).joinToString(" · ")) {
                DeleteButton(device.name) { remote.act { Cluster.unpair(http, device) } }
            }
        }
    }
}

@Composable
private fun NewPairing(enabled: Boolean, onPair: (String, Boolean) -> Unit) = Tray("Pair a device") {
    var name by rememberSaveable { mutableStateOf("") }
    var server by rememberSaveable { mutableStateOf(false) }
    OneOf(listOf(false to "My phone or computer", true to "Another LocalAI server"), server, { server = it })
    Field(name, { name = it }, "Its name", Icons.Outlined.Devices)
    Hint(if (server) "That server may use every model of this one." else "The device signs in as you.")
    MainButton("Show the code", Icons.Outlined.QrCode2, enabled = enabled && name.isNotBlank()) { onPair(name.trim(), server) }
}

/** The code of a new device, which is as good as a key: it isn't kept, and gone with the page. */
@Composable
private fun PairingCard(pairing: Pairing, onDone: () -> Unit) = Tray("Scan this with the device") {
    val copy = rememberCopy()
    remember(pairing) { qr(pairing.link) }?.let { Image(it, "QR code", Modifier.fillMaxWidth().aspectRatio(1f), filterQuality = FilterQuality.None) }
    Hint("Works once, until ${moment(pairing.until)}. Whoever has it can connect.")
    Buttons {
        SideButton("Copy the link", Icons.Outlined.ContentCopy) { copy(pairing.link) }
        TextButton(onClick = onDone) { Text("Done") }
    }
}

/** [text] as a QR code, one pixel a square; null when it is too long for one. */
fun qr(text: String): ImageBitmap? = try {
    val code = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0)
    val dots = IntArray(code.width * code.height) { if (code[it % code.width, it / code.width]) Color.BLACK else Color.WHITE }
    Bitmap.createBitmap(dots, code.width, code.height, Bitmap.Config.ARGB_8888).asImageBitmap()
} catch (_: WriterException) {
    null
}
