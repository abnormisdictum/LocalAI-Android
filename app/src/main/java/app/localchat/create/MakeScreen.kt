package app.localchat.create

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import app.localchat.chat.FileThumb
import app.localchat.chat.duration
import app.localchat.chat.finish
import app.localchat.chat.pending
import app.localchat.core.Errors
import app.localchat.core.Http
import app.localchat.core.Page
import app.localchat.core.Place
import app.localchat.core.optional
import app.localchat.core.start
import app.localchat.core.text
import app.localchat.core.tr
import app.localchat.files.Files
import app.localchat.files.Look
import app.localchat.files.PickFile
import app.localchat.files.what
import app.localchat.inbox.Alerts
import app.localchat.server.Models
import app.localchat.ui.Choice
import app.localchat.ui.DeleteButton
import app.localchat.ui.ErrorBanner
import app.localchat.ui.Hint
import app.localchat.ui.LocalDevMode
import app.localchat.ui.MainButton
import app.localchat.ui.OneOf
import app.localchat.ui.PanelRow
import app.localchat.ui.Section
import app.localchat.ui.SettingSlider
import app.localchat.ui.Stack
import app.localchat.ui.Status
import app.localchat.ui.Tray
import app.localchat.ui.rememberRemote
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** What an order can say beyond its words: by craft, the server's name for a choice, its title, and what can be picked. "" leaves it to the model. */
internal val CHOICES: Map<Craft, List<Triple<String, String, List<Pair<String, String>>>>> get() = run {
    val shapes = Triple("size", tr("Shape"), listOf("" to tr("As the model likes"), "1024x1024" to tr("Square"), "1344x768" to tr("Wide"), "768x1344" to tr("Tall")))
    mapOf(
        Craft.PICTURE to listOf(shapes, Triple("n", tr("How many"), listOf("" to "1", "2" to "2", "4" to "4"))),
        Craft.VIDEO to listOf(
            Triple("seconds", tr("Length"), listOf("" to tr("As the model likes"), "3" to tr("3 seconds"), "5" to tr("5 seconds"), "10" to tr("10 seconds"))),
            Triple("size", tr("Shape"), listOf("" to tr("As the model likes"), "832x480" to tr("Wide, 832 × 480"), "480x832" to tr("Tall, 480 × 832"), "512x512" to tr("Square, 512 × 512"))),
        ),
        Craft.MUSIC to listOf(
            Triple("duration_seconds", tr("Length"), listOf("" to tr("As the model likes"), "10" to tr("10 seconds"), "30" to tr("30 seconds"), "120" to tr("2 minutes"))),
            Triple("instrumental", tr("Singing"), listOf("" to tr("As the model likes"), "true" to tr("No singing"), "false" to tr("With singing"))),
        ),
        Craft.OBJECT to listOf(
            Triple("quality", tr("Detail"), listOf("" to tr("Standard"), "coarse" to tr("Quick"), "1024" to tr("Fine"))),
            Triple("background", tr("Background of the picture"), listOf("" to tr("Removed when needed"), "keep" to tr("Kept"), "white" to tr("White"), "black" to tr("Black"))),
        ),
        Craft.ENLARGE to listOf(Triple("scale", tr("How much"), listOf("2" to "2×", "" to "4×"))),
        Craft.SIMPLIFY to listOf(Triple("detail", tr("How many corners stay"), listOf("" to tr("Few"), "1" to tr("More"), "0.5" to tr("Most")))),
        Craft.CLEAN to listOf(Triple("for", tr("What to do"), listOf("clear" to tr("Voice clearer"), "" to tr("No echo"), "voice" to tr("Another voice")))),
    )
}

private val WORDS get() = mapOf(
    Craft.PICTURE to tr("What should be in the picture?"), Craft.VIDEO to tr("What should happen?"), Craft.SPEECH to tr("What should be said?"),
    Craft.MUSIC to tr("What should it sound like?"), Craft.EDIT to tr("What should be different?"), Craft.PAINT to tr("What should be in the painted area?"),
)

private val FILES = mapOf(
    Craft.VIDEO to listOf(Role.START, Role.END), Craft.EDIT to listOf(Role.PICTURE), Craft.PAINT to listOf(Role.PICTURE), Craft.ENLARGE to listOf(Role.PICTURE),
    Craft.OBJECT to listOf(Role.PICTURE), Craft.WRITE to listOf(Role.SOUND), Craft.CLEAN to listOf(Role.SOUND), Craft.SIMPLIFY to listOf(Role.MESH),
)

/** An order to fill in and give, and what came of those given here. */
@Composable
fun MakeScreen(http: Http, page: Page, go: (Page) -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    var kept by rememberSaveable { mutableStateOf(page.name) }
    val order = remember(kept) { Order.of(kept) ?: Order(Craft.PICTURE) }
    val change = { next: Order -> kept = next.json() }
    val craft = order.craft
    val remote = rememberRemote { Models.detailed(http).filter { !it.disabled && craft.flag in it.capabilities }.map { it.id } }
    val models = remote.data.orEmpty()
    LaunchedEffect(models) { if (models.isNotEmpty() && order.model !in models) change(order.copy(model = models.first())) }
    val makings by Workshop.makings.collectAsState()
    val area = remember { Area() }
    val mine = makings.filter { it.server.config.place == http.config.place && it.order.craft == craft }.sortedByDescending(Making::started)
    Section(craft.title, onBack, remote) {
        Stack {
            mine.filter(Making::going).forEach { BeingMade(it) }
            mine.firstOrNull { !it.going }?.let { last ->
                last.failed?.let { ErrorBanner(Errors.describe(it, LocalDevMode.current), tr("Dismiss")) { Workshop.stop(last.id) } }
                if (last.made.isNotEmpty()) Tray(tr("Ready")) {
                    Hint(tr("{} · saved in Files, Create", last.order.title()))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        last.made.forEach { path -> FileThumb(http, path, 104.dp) { go(Page(Place.MADE, listOf(path) + (last.made - path))) } }
                    }
                    MainButton(tr("Open"), Icons.AutoMirrored.Outlined.OpenInNew) { go(Page(Place.MADE, last.made)) }
                }
            }
            WORDS[craft]?.let { question ->
                Tray {
                    OutlinedTextField(order.words, { change(order.copy(words = it)) }, label = { Text(question) }, minLines = 3, maxLines = 12, modifier = Modifier.fillMaxWidth())
                    if (craft == Craft.MUSIC) OutlinedTextField(order.choices["lyrics"].orEmpty(), { change(order.with("lyrics", it)) }, label = { Text(tr("Words of the song (optional)")) }, minLines = 2, maxLines = 12, modifier = Modifier.fillMaxWidth())
                    if (craft == Craft.PICTURE) OutlinedTextField(order.choices["without"].orEmpty(), { change(order.with("without", it)) }, label = { Text(tr("What to leave out (optional)")) }, maxLines = 3, modifier = Modifier.fillMaxWidth())
                }
            }
            val roles = FILES[craft].orEmpty() + if (order.choices["for"] == "voice") listOf(Role.REFERENCE) else emptyList()
            if (roles.isNotEmpty()) Tray { roles.forEach { role -> Source(http, role, order.files[role], needed = craft != Craft.VIDEO) { if (role == Role.PICTURE) area.clear(); change(order.with(role, it)) } } }
            if (craft == Craft.WRITE) Recordings { change(order.with(Role.SOUND, it)) }
            if (craft == Craft.PAINT) order.files[Role.PICTURE]?.let { picture -> Tray(tr("Paint over what should change")) { PaintArea(http, picture, area) } }
            if (craft == Craft.SPEECH) Voices(http, order, change, onAdd = { go(Page(Place.VOICES)) })
            if (CHOICES[craft] != null || models.size > 1) Tray {
                CHOICES[craft].orEmpty().forEach { (name, title, options) -> Choice(title, options, order.choices[name].orEmpty(), onPick = { change(order.with(name, it)) }) }
                if (models.size > 1) Choice(tr("Model"), models.map { it to it }, order.model, onPick = { change(order.copy(model = it, choices = order.choices - "voice")) })
            }
            // A painted area becomes a file only when the order is given.
            val ready = if (craft == Craft.PAINT && !area.isEmpty) order.with(Role.MASK, "painted") else order
            val problem = if (remote.data == null) "" else ready.problem
            if (!problem.isNullOrEmpty()) Hint(problem)
            MainButton(DO.getValue(craft), craft.icon, enabled = problem == null, modifier = Modifier.fillMaxWidth()) {
                Workshop.start(context, http, if (craft == Craft.PAINT) order.with(Role.MASK, area.save(context.cacheDir).toUri().toString()) else order)
            }
        }
    }
}

private val DO = Craft.entries.associateWith {
    when (it) {
        Craft.PICTURE -> tr("Make picture")
        Craft.VIDEO -> tr("Make video")
        Craft.SPEECH -> tr("Make speech")
        Craft.MUSIC -> tr("Make sound")
        Craft.WRITE -> tr("Write it down")
        Craft.OBJECT -> tr("Make 3D object")
        Craft.CLEAN -> tr("Clean it up")
        Craft.EDIT, Craft.PAINT -> tr("Change it")
        Craft.ENLARGE -> tr("Enlarge it")
        Craft.SIMPLIFY -> tr("Take corners away")
    }
}

/** Something the server works on, for how long, and a way to stop it. */
@Composable
private fun BeingMade(making: Making) = Tray {
    val now by produceState(System.currentTimeMillis(), making.id) { while (true) { delay(1000); value = System.currentTimeMillis() } }
    Text(making.order.title())
    LinearProgressIndicator(Modifier.fillMaxWidth())
    Row(verticalAlignment = Alignment.CenterVertically) {
        val seconds = ((now - making.started) / 1000).coerceAtLeast(0)
        Text(tr("Being made for {}", if (seconds < 60) tr("{} s", seconds) else tr("{} min {} s", seconds / 60, seconds % 60)), Modifier.weight(1f))
        OutlinedButton(onClick = { Workshop.stop(making.id) }) { Text(tr("Stop")) }
    }
    Hint(if (Alerts.of(LocalContext.current).allowed) tr("The server doesn’t say how far it is. You can leave this page: a notification tells you when it is ready.") else tr("The server doesn’t say how far it is. You can leave this page."))
}

/** The file for [role]: which one is chosen, and choosing another from this phone or from the person's files. */
@Composable
fun Source(http: Http, role: Role, file: String?, needed: Boolean, onPick: (String?) -> Unit) {
    val context = LocalContext.current
    val looks = when (role) {
        Role.SOUND, Role.REFERENCE -> arrayOf(Look.SOUND, Look.VIDEO)
        Role.MESH -> arrayOf(Look.OBJECT)
        else -> arrayOf(Look.IMAGE)
    }
    var menu by remember { mutableStateOf(false) }
    var walking by rememberSaveable { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let { onPick(it.toString()) } }
    val name = remember(file) { file?.let { if (it.startsWith("/")) Files.name(it) else context.contentResolver.pending(it.toUri()).name } }
    PanelRow(role.label, name?.let { "$it · " + if (file.orEmpty().startsWith("/")) tr("from your files") else tr("from this phone") } ?: if (needed) tr("Not chosen yet") else tr("None")) {
        Box {
            OutlinedButton(onClick = { menu = true }) { Text(if (file == null) tr("Choose") else tr("Change")) }
            DropdownMenu(menu, onDismissRequest = { menu = false }) {
                if (role != Role.MESH) DropdownMenuItem(text = { Text(tr("From this phone")) }, onClick = { menu = false; picker.launch(if (Look.IMAGE in looks) arrayOf("image/*") else arrayOf("audio/*", "video/*")) })
                DropdownMenuItem(text = { Text(tr("From your files")) }, onClick = { menu = false; walking = true })
                if (file != null && !needed) DropdownMenuItem(text = { Text(tr("None")) }, onClick = { menu = false; onPick(null) })
            }
        }
    }
    if (walking) PickFile(http, *looks, onDismiss = { walking = false }) { walking = false; onPick(it) }
}

/** Recording a meeting, and the recordings that wait to be written down. */
@Composable
private fun Recordings(onUse: (String) -> Unit) = Tray {
    val context = LocalContext.current
    val since by Meeting.since.collectAsState()
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) Meeting.record(context) }
    if (since > 0) {
        val now by produceState(System.currentTimeMillis(), since) { while (true) { delay(1000); value = System.currentTimeMillis() } }
        PanelRow(tr("Recording · {}", duration(((now - since) / 1000).coerceAtLeast(0).toInt())), tr("Goes on with the screen off. Tell everyone that you record."), Icons.Outlined.Mic) {
            Button(onClick = { Meeting.finish(context) }) { Text(tr("Stop")) }
        }
    } else {
        PanelRow(tr("Record a meeting"), tr("Keeps recording with the screen off"), Icons.Outlined.Mic, onClick = {
            if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) Meeting.record(context) else ask.launch(Manifest.permission.RECORD_AUDIO)
        })
        var waiting by remember { mutableStateOf(Meeting.waiting(context)) }
        waiting.forEach { file ->
            PanelRow(file.nameWithoutExtension, tr("Not written down yet"), onClick = null) {
                Row {
                    TextButton(onClick = { onUse(file.toUri().toString()) }) { Text(tr("Use")) }
                    DeleteButton(file.nameWithoutExtension) { file.delete(); waiting = waiting - file }
                }
            }
        }
    }
}

/** Which voice speaks, how fast, and adding one. */
@Composable
private fun Voices(http: Http, order: Order, change: (Order) -> Unit, onAdd: () -> Unit) = Tray(tr("Voice")) {
    val voices = key(order.model) { rememberRemote { if (order.model.isEmpty()) emptyList() else Speakers.of(http, order.model) + Speakers.own(http) } }
    Status(voices)
    val options = listOf("" to tr("The model's own")) + voices.data.orEmpty().map { it.key to if (it.id.isEmpty()) it.name else tr("{} (yours)", it.name) }
    OneOf(options, order.choices["voice"].orEmpty(), onPick = { change(order.with("voice", it)) }) { AssistChip(onClick = onAdd, label = { Text(tr("Add a voice")) }, leadingIcon = { Icon(Icons.Outlined.Add, null, Modifier.size(18.dp)) }) }
    val speed = order.choices["speed"]?.toFloatOrNull() ?: 1f
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(tr("Speed"))
        SettingSlider(speed, 0.5f..2f, onChange = { change(order.with("speed", (Math.round(it * 10) / 10f).takeIf { fast -> fast != 1f }?.toString())) }, steps = 14, modifier = Modifier.weight(1f).semantics { contentDescription = tr("Speed") })
        Text("$speed×")
    }
}
