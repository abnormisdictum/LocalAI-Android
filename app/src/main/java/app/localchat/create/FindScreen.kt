package app.localchat.create

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.outlined.ImageSearch
import androidx.compose.material.icons.outlined.People
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import app.localchat.AppViewModel
import app.localchat.chat.pending
import app.localchat.core.Http
import app.localchat.core.Page
import app.localchat.core.all
import app.localchat.core.optional
import app.localchat.core.text
import app.localchat.core.tr
import app.localchat.files.Files
import app.localchat.files.Look
import app.localchat.projects.chats
import app.localchat.server.Models
import app.localchat.ui.Buttons
import app.localchat.ui.Hint
import app.localchat.ui.LocalAccess
import app.localchat.ui.MainButton
import app.localchat.ui.PanelRow
import app.localchat.ui.Section
import app.localchat.ui.SettingSlider
import app.localchat.ui.SideButton
import app.localchat.ui.Stack
import app.localchat.ui.Status
import app.localchat.ui.SwitchRow
import app.localchat.ui.Tray
import app.localchat.ui.rememberRemote
import java.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNot
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/** Looking into a picture: what is in it, how far away it is, and who. */
@Composable
fun FindScreen(vm: AppViewModel, page: Page, onBack: () -> Unit) {
    val http = vm.session.http
    val access = LocalAccess.current
    var picture by rememberSaveable { mutableStateOf(page.name.ifEmpty { null }) }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val models = rememberRemote { Models.detailed(http).filterNot { it.disabled } }
    val having = { flag: String -> models.data.orEmpty().filter { flag in it.capabilities }.map { it.id } }
    val tabs = listOf(tr("Things"), tr("Depth")) + if (access.can(Sense.FACE.feature)) listOf(tr("Faces")) else emptyList()
    Section(tr("Find in a picture"), onBack, models) {
        PrimaryTabRow(selectedTabIndex = tab) { tabs.forEachIndexed { index, label -> Tab(tab == index, onClick = { tab = index }, text = { Text(label) }) } }
        Stack {
            Tray { Source(http, Role.PICTURE, picture, needed = true) { picture = it } }
            val address = picture ?: return@Stack
            val shown = rememberPicture(http, address)
            Status(shown)
            val image = shown.data?.let { full -> remember(full) { Looking.small(full) } } ?: return@Stack
            if (models.data == null) return@Stack
            key(address, tab) {
                when (tabs[tab]) {
                    tr("Things") -> Things(http, having("FLAG_DETECTION") - having(Sense.FACE.flag).toSet(), image) { vm.bring(address, tr("What is in this picture?")) }
                    tr("Depth") -> Depth(http, having("FLAG_DEPTH"), image)
                    else -> Faces(vm, having(Sense.FACE.flag), image)
                }
            }
        }
    }
}

/** Whose voice a recording is. */
@Composable
fun WhoScreen(vm: AppViewModel, page: Page, onBack: () -> Unit) {
    val http = vm.session.http
    val context = LocalContext.current
    var sound by rememberSaveable { mutableStateOf(page.name.ifEmpty { null }) }
    val models = rememberRemote { Models.detailed(http).filter { !it.disabled && Sense.VOICE.flag in it.capabilities }.map { it.id } }
    Section(tr("Whose voice is this?"), onBack, models) {
        Stack {
            Tray { Source(http, Role.SOUND, sound, needed = true) { sound = it } }
            val address = sound ?: return@Stack
            val model = models.data?.firstOrNull() ?: return@Stack Missing(models.data != null)
            key(address) {
                val sample = rememberRemote { withContext(Dispatchers.IO) { recording(http, context, address) } }
                Status(sample)
                sample.data?.let { People(vm, Sense.VOICE, model, listOf(it)) }
            }
            Guesses(vm)
        }
    }
}

/** The recording at [address] as the server takes it. */
private suspend fun recording(http: Http, context: Context, address: String): String {
    val bytes = if (address.startsWith("/")) http.call("GET", Files.parcel(address).route, patience = Http.LONG) { it.all(LARGEST) }
    else context.contentResolver.pending(address.toUri()).upload(context.contentResolver).open().use { it.all(LARGEST) }
    return Base64.getEncoder().encodeToString(bytes)
}

/** A voice is known after seconds; longer recordings only take long to send. */
private const val LARGEST = 25 shl 20

@Composable
private fun Missing(known: Boolean) {
    if (known) Hint(tr("Your server has no model for this yet. An administrator can install one under More, Models."))
}

@Composable
private fun Things(http: Http, models: List<String>, picture: Bitmap, onAsk: () -> Unit) {
    val model = models.firstOrNull() ?: return Missing(true)
    var words by rememberSaveable { mutableStateOf("") }
    var from by rememberSaveable { mutableFloatStateOf(0.5f) }
    // Everything the model is at all sure of is asked for once; the slider then only shows more or less of it.
    val remote = rememberRemote { Looking.things(http, model, picture, words, LEAST) }
    val found = remote.data.orEmpty().filter { it.sure >= from }
    Marked(picture, found.map { it to "${it.name} ${percent(it.sure)}" })
    Status(remote)
    Tray {
        OutlinedTextField(words, { words = it }, label = { Text(tr("Look for (optional)")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Text(tr("Show from {} sure", percent(from.toDouble())))
        SettingSlider(from, LEAST..1f, onChange = { from = it }, modifier = Modifier.semantics { contentDescription = tr("How sure") })
        Buttons {
            MainButton(tr("Find again"), Icons.Outlined.ImageSearch, enabled = !remote.busy) { remote.reload() }
            SideButton(tr("Ask in a chat"), Icons.AutoMirrored.Outlined.Chat, onClick = onAsk)
        }
    }
    if (remote.data != null) Tray(if (found.isEmpty()) tr("Nothing found") else tr("{} found", found.size)) {
        found.forEach { PanelRow(it.name.replaceFirstChar(Char::uppercase), tr("{} sure", percent(it.sure))) }
    }
}

private const val LEAST = 0.1f

private fun percent(sure: Double) = "${Math.round(sure * 100)}%"

@Composable
private fun Depth(http: Http, models: List<String>, picture: Bitmap) {
    val model = models.firstOrNull() ?: return Missing(true)
    val remote = rememberRemote { withContext(Dispatchers.Default) { Looking.depth(http, model, picture) } }
    Marked(remote.data ?: picture, emptyList())
    Status(remote)
    if (remote.data != null) Hint(tr("The brighter, the nearer."))
}

@Composable
private fun Faces(vm: AppViewModel, models: List<String>, picture: Bitmap) {
    val http = vm.session.http
    val model = models.firstOrNull() ?: return Missing(true)
    val faces = rememberRemote { Looking.things(http, model, picture) }
    Marked(picture, faces.data.orEmpty().mapIndexed { index, face -> face to "${index + 1}" })
    Status(faces)
    val found = faces.data ?: return
    if (found.isEmpty()) Hint(tr("No faces found in this picture."))
    else People(vm, Sense.FACE, model, remember(found) { found.map { Looking.base64(Looking.cut(picture, it)) } })
    Guesses(vm)
}

/** Whom the server takes each of the [samples] for, with a way to give a name or have it forgotten. */
@Composable
private fun People(vm: AppViewModel, sense: Sense, model: String, samples: List<String>) {
    val http = vm.session.http
    var naming by rememberSaveable { mutableStateOf<Int?>(null) }
    val guess = vm.session.guess
    val remote = key(guess) {
        rememberRemote {
            samples.map { sample -> Looking.who(http, sense, model, sample) to if (guess) optional("") { Looking.guess(http, sense, model, sample) } else "" }
        }
    }
    Status(remote)
    Tray {
        remote.data.orEmpty().forEachIndexed { index, (known, guessed) ->
            val number = if (samples.size > 1) "${index + 1}. " else ""
            val about = (known?.let { tr("{} sure", percent(it.sure)) } ?: tr("Not known to your server")) + if (guessed.isEmpty()) "" else tr("\nGuess: {}", guessed)
            PanelRow(number + (known?.name ?: tr("Unknown")), about, Icons.Outlined.Person) {
                if (known == null) FilledTonalButton(onClick = { naming = index }) { Text(tr("Add a name")) }
                else OutlinedButton(onClick = { remote.act { Looking.forget(http, sense, known.id) } }) { Text(tr("Forget")) }
            }
        }
    }
    naming?.let { index ->
        var name by rememberSaveable(index) { mutableStateOf("") }
        var agreed by rememberSaveable(index) { mutableStateOf(false) }
        Tray(if (sense == Sense.FACE) tr("Remember a face") else tr("Remember a voice")) {
            OutlinedTextField(name, { name = it }, label = { Text(tr("Name")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
            SwitchRow(tr("This person agreed to be recognised"), "", on = agreed) { agreed = it }
            Hint(if (sense == Sense.FACE) tr("A description of the face is kept on your server, not on this phone.") else tr("A description of the voice is kept on your server, not on this phone."))
            Buttons {
                Button(onClick = { naming = null; remote.act { Looking.remember(http, sense, model, samples[index], name.trim()) } }, enabled = agreed && name.isNotBlank()) { Text(tr("Remember")) }
                OutlinedButton(onClick = { naming = null }) { Text(tr("Cancel")) }
            }
        }
    }
}

/** Whether the server may guess about people, off until turned on, with what it does with that. */
@Composable
private fun Guesses(vm: AppViewModel) = Tray(tr("Guess age, gender and mood")) {
    Hint(tr("LocalAI can guess these from a picture or a voice recording. It only does so when you ask, shows the result here and uses it for nothing else: not for recognising people, not in your chats. The guesses are often wrong."))
    Hint(tr("LocalAI doesn't save them, unless an administrator has turned on tracing. Then the picture or recording and the guesses can be kept in the server's log, where administrators can see them."))
    SwitchRow(tr("Show guesses"), "", on = vm.session.guess, onSet = vm.session::saveGuess)
}

/** A picture with a frame and a label around each thing found in it. */
@Composable
private fun Marked(picture: Bitmap, found: List<Pair<Found, String>>) = BoxWithConstraints(Modifier.fillMaxWidth().aspectRatio(picture.width.toFloat() / picture.height).clip(MaterialTheme.shapes.large)) {
    Image(picture.asImageBitmap(), tr("Picture"), Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
    found.forEach { (thing, label) ->
        Box(Modifier.offset(maxWidth * thing.left, maxHeight * thing.top).size(maxWidth * thing.width, maxHeight * thing.height).border(2.dp, Color.White)) {
            Text(label, Modifier.background(MaterialTheme.colorScheme.inverseSurface).padding(horizontal = 4.dp), color = MaterialTheme.colorScheme.inverseOnSurface, style = MaterialTheme.typography.labelSmall, maxLines = 1, softWrap = false)
        }
    }
}
