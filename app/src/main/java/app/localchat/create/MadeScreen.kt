package app.localchat.create

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.SaveAlt
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Subtitles
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material.icons.outlined.ViewInAr
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.localchat.AppViewModel
import app.localchat.chat.FileThumb
import app.localchat.chat.duration
import app.localchat.core.Http
import app.localchat.core.Page
import app.localchat.core.Place
import app.localchat.core.Upload
import app.localchat.core.start
import app.localchat.core.tr
import app.localchat.files.Copied
import app.localchat.files.Files
import app.localchat.files.Film
import app.localchat.files.Look
import app.localchat.files.PlayBar
import app.localchat.files.Takeout
import app.localchat.files.TakeoutStatus
import app.localchat.files.rememberPlayer
import app.localchat.files.rememberTakeout
import app.localchat.files.what
import app.localchat.knowledge.Knowledge
import app.localchat.knowledge.Library
import app.localchat.ui.AskText
import app.localchat.ui.Buttons
import app.localchat.ui.ErrorBanner
import app.localchat.ui.Hint
import app.localchat.ui.Item
import app.localchat.ui.LocalAccess
import app.localchat.ui.MainButton
import app.localchat.ui.PanelRow
import app.localchat.ui.Section
import app.localchat.ui.SideButton
import app.localchat.ui.Stack
import app.localchat.ui.Status
import app.localchat.ui.Tray
import app.localchat.ui.rememberRemote
import app.localchat.ui.rememberShare
import java.io.File
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/** Something that was made: what it is, what to do with it, and how it was made. More than one name means they were made together. */
@Composable
fun MadeScreen(vm: AppViewModel, page: Page, go: (Page) -> Unit, onBack: () -> Unit) {
    val http = vm.session.http
    var path by rememberSaveable { mutableStateOf(page.name) }
    val recipe = key(path) { rememberRemote { listOfNotNull(Studio.recipe(http, path)) } } // a list, since "not known" is an answer too
    val order = recipe.data?.firstOrNull()
    val takeout = rememberTakeout(http)
    val look = Files.look(path)
    val title = when {
        look == Look.IMAGE -> tr("Picture")
        look == Look.VIDEO -> tr("Video")
        else -> order?.title() ?: Files.name(path).substringBeforeLast('.')
    }
    Section(title, onBack, actions = { IconButton(onClick = { takeout.share(Files.parcel(path)) }) { Icon(Icons.Outlined.Share, tr("Share")) } }) {
        TakeoutStatus(takeout)
        Stack {
            if (path.endsWith(".srt")) {
                Written(vm, path, order, takeout, go)
            } else {
                key(path) { Creation(http, path, onOpen = { go(Page(Place.FILE, path)) }) }
                if (page.names.size > 1) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { page.names.sorted().forEach { each -> FileThumb(http, each, 72.dp) { path = each } } }
                Buttons {
                    MainButton(if (look == Look.OBJECT) tr("Save (GLB)") else tr("Save"), Icons.Outlined.SaveAlt) { takeout.save(Files.parcel(path)) }
                    SideButton(tr("Share"), Icons.Outlined.Share) { takeout.share(Files.parcel(path)) }
                    if (look != Look.OBJECT) SideButton(tr("Use in chat"), Icons.AutoMirrored.Outlined.Chat) { vm.bring(path) }
                    if (look == Look.OBJECT) order?.files?.get(Role.PICTURE)?.let { picture -> SideButton(tr("Make it move"), Icons.Outlined.Videocam) { go(making(Order(Craft.VIDEO, files = mapOf(Role.START to picture)))) } }
                    if (look == Look.OBJECT) SideButton(tr("Fewer corners"), Icons.Outlined.ViewInAr) { go(making(Order(Craft.SIMPLIFY, files = mapOf(Role.MESH to path)))) }
                    if (look == Look.SOUND) SideButton(tr("Write it down"), Icons.Outlined.GraphicEq) { go(making(Order(Craft.WRITE, files = mapOf(Role.SOUND to path)))) }
                }
                if (look == Look.IMAGE) Tray(tr("Do more with it")) {
                    val access = LocalAccess.current
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(
                            tr("Edit with words") to Order(Craft.EDIT, files = mapOf(Role.PICTURE to path)),
                            tr("Paint an area") to Order(Craft.PAINT, files = mapOf(Role.PICTURE to path)),
                            tr("Enlarge") to Order(Craft.ENLARGE, files = mapOf(Role.PICTURE to path)),
                            tr("Animate") to Order(Craft.VIDEO, files = mapOf(Role.START to path)),
                            tr("Make 3D") to Order(Craft.OBJECT, files = mapOf(Role.PICTURE to path)),
                        ).filter { (_, next) -> access.can(next.craft.feature) }.forEach { (label, next) -> AssistChip(onClick = { go(making(next)) }, label = { Text(label) }) }
                        AssistChip(onClick = { vm.bring(path, tr("Describe this picture.")) }, label = { Text(tr("Describe")) })
                        if (access.can("detection")) AssistChip(onClick = { go(Page(Place.FIND, path)) }, label = { Text(tr("Find things")) })
                    }
                }
            }
            if (order?.craft == Craft.CLEAN) order.files[Role.SOUND]?.let { before -> Tray(tr("Before")) { Heard(http, before) } }
            Status(recipe)
            order?.let { made ->
                Tray {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(tr("How it was made"), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                        // A painted area can't be shown again as strokes, so it is painted anew.
                        SideButton(tr("Change and run"), Icons.Outlined.Refresh) { go(making(made.with(Role.MASK, null))) }
                    }
                    if (made.words.isNotEmpty()) Text(made.words)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        (listOf(made.model) + facts(made)).filter(String::isNotEmpty).forEach { SuggestionChip(onClick = {}, enabled = false, label = { Text(it) }) }
                    }
                    made.files.filterKeys { it != Role.MASK }.forEach { (role, file) -> PanelRow(role.label, Files.name(file), onClick = { go(Page(Place.FILE, file)) }) }
                }
            }
        }
    }
}

/** The choices of [order] in the words they were offered in. */
fun facts(order: Order): List<String> = order.choices.map { (name, value) ->
    val (_, title, options) = CHOICES[order.craft].orEmpty().find { it.first == name } ?: Triple(name, "", emptyList())
    options.find { it.first == value }?.second?.let { if (name == "n") tr("{} pictures", it) else it }
        ?: when (name) { "seed" -> tr("Seed {}", value); "speed" -> tr("Speed {}×", value); "without" -> tr("Without: {}", value); "lyrics" -> ""; else -> if (title.isEmpty()) value.substringAfterLast('/') else "$title: $value" }
}

/** What is at [path], to look at or listen to. */
@Composable
private fun Creation(http: Http, path: String, onOpen: () -> Unit) = when (Files.look(path)) {
    Look.IMAGE -> {
        val picture = rememberPicture(http, path)
        Status(picture)
        picture.data?.let { image ->
            Image(image.asImageBitmap(), tr("Picture"), Modifier.fillMaxWidth().aspectRatio(image.width.toFloat() / image.height).clip(MaterialTheme.shapes.extraLarge).clickable(onClickLabel = tr("Look closer"), onClick = onOpen))
        }
    }
    Look.VIDEO, Look.SOUND -> Tray { Heard(http, path) }
    Look.OBJECT -> Copied(http, path) { file -> Solid(file) }
    else -> Item(Files.name(path), Icons.Outlined.Description, onClick = onOpen)
}

/** A sound or video with its controls. */
@Composable
fun Heard(http: Http, path: String) = Copied(http, path) { file ->
    val player = rememberPlayer(file)
    if (player.failed) Hint(tr("This phone can't play this file. Save it, or share it to an app that plays it.")) else {
        if (player.shape > 0) Film(player, Modifier.fillMaxWidth())
        PlayBar(player)
    }
}

/** A 3D object that can be turned. */
@Composable
private fun Solid(file: File) {
    val read by produceState<Result<Glb>?>(null, file) { value = withContext(Dispatchers.Default) { runCatching { Glb.read(file.readBytes()) } } }
    read?.onSuccess { glb ->
        ModelView(glb, Modifier.fillMaxWidth().aspectRatio(1f))
        Hint(tr("Drag to turn it, pinch to come closer. {} sides.", "%,d".format(glb.sides)))
    }?.onFailure { ErrorBanner(it.message ?: tr("This 3D object can't be shown.")) }
}

/** Speech that was written down: who spoke when, the words, and what to do with them. */
@Composable
private fun ColumnScope.Written(vm: AppViewModel, path: String, order: Order?, takeout: Takeout, go: (Page) -> Unit) {
    val http = vm.session.http
    val remote = rememberRemote { Transcript.read(Files.text(http, path).first) }
    Status(remote)
    val transcript = remote.data ?: return
    var naming by rememberSaveable { mutableStateOf<String?>(null) }
    var adding by rememberSaveable { mutableStateOf(false) }
    val share = rememberShare()
    val colours = listOf(MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.tertiary, MaterialTheme.colorScheme.secondary, MaterialTheme.colorScheme.error)
    val colour = { speaker: String -> colours[transcript.speakers.indexOf(speaker).coerceAtLeast(0) % colours.size] }
    Tray {
        transcript.speakers.forEach { speaker ->
            Row(Modifier.clip(MaterialTheme.shapes.small).clickable(onClickLabel = tr("Rename {}", speaker)) { naming = speaker }, verticalAlignment = Alignment.CenterVertically) {
                Text(speaker, Modifier.width(96.dp), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge)
                val rest = MaterialTheme.colorScheme.surfaceContainerHighest
                val own = colour(speaker)
                Canvas(Modifier.weight(1f).height(12.dp)) {
                    drawRoundRect(rest, cornerRadius = CornerRadius(4.dp.toPx()))
                    transcript.parts.filter { it.speaker == speaker }.forEach { said ->
                        val scale = size.width / transcript.seconds.coerceAtLeast(1.0).toFloat()
                        drawRect(own, Offset(said.start.toFloat() * scale, 0f), Size((said.end - said.start).toFloat() * scale, size.height))
                    }
                }
            }
        }
        if (transcript.speakers.isNotEmpty()) Hint(tr("Tap a speaker to give them a name."))
        order?.files?.get(Role.SOUND)?.let { Heard(http, it) }
        Hint(duration(transcript.seconds.toInt()) + when (transcript.speakers.size) { 0 -> ""; 1 -> " · " + tr("1 speaker"); else -> " · " + tr("{} speakers", transcript.speakers.size) })
    }
    Buttons {
        MainButton(tr("Summarise in a chat"), Icons.AutoMirrored.Outlined.Chat) { vm.bring(path, tr("Summarise this transcript: what was decided, and what is left to do.")) }
        SideButton(tr("Subtitles (SRT)"), Icons.Outlined.Subtitles) { takeout.save(Files.parcel(path)) }
        SideButton(tr("Text"), Icons.Outlined.Description) { share(transcript.text()) }
        if (LocalAccess.current.can("collections")) SideButton(tr("Add to Knowledge"), Icons.AutoMirrored.Outlined.MenuBook) { adding = true }
    }
    Tray(tr("Transcript")) {
        if (transcript.parts.isEmpty()) Hint(tr("No words were heard in this recording."))
        SelectionContainer {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                transcript.turns().forEach { said ->
                    Column {
                        Text(listOf(said.speaker, duration(said.start.toInt())).filter(String::isNotEmpty).joinToString(" · "), style = MaterialTheme.typography.labelLarge, color = colour(said.speaker))
                        Text(said.text)
                    }
                }
            }
        }
    }
    naming?.let { speaker ->
        AskText(tr("Who is this?"), tr("Name"), Icons.Outlined.Person, onDone = { name -> naming = null; remote.act { Studio.rewrite(http, path, transcript.named(speaker, name)) } }, onDismiss = { naming = null }, initial = speaker, action = tr("Save"))
    }
    if (adding) PickCollection(http, onDismiss = { adding = false }) { collection ->
        adding = false
        remote.act {
            val text = transcript.text().toByteArray()
            Knowledge.upload(http, collection, Upload(Files.name(path).substringBeforeLast('.') + ".md", "text/markdown", text.size.toLong()) { text.inputStream() })
            vm.feedback.notice = tr("Added to {}.", collection)
        }
    }
}

/** Asks for one of the person's collections in Knowledge. */
@Composable
fun PickCollection(http: Http, onDismiss: () -> Unit, onPick: (String) -> Unit) {
    val collections = rememberRemote { Knowledge.collections(http) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Add to Knowledge")) },
        text = {
            Column {
                Status(collections)
                if (collections.data?.isEmpty() == true) Hint(tr("There is no collection yet. Make one in Library, Knowledge."))
                LazyColumn(Modifier.heightIn(max = 360.dp)) { items(collections.data.orEmpty()) { name -> Item(name, Icons.AutoMirrored.Outlined.MenuBook, onClick = { onPick(name) }) } }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Cancel")) } },
    )
}
