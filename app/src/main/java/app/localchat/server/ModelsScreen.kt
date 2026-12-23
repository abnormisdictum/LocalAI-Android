package app.localchat.server

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Downloading
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.TravelExplore
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.localchat.core.Http
import app.localchat.core.Page
import app.localchat.core.Place
import app.localchat.core.optional
import app.localchat.core.tr
import app.localchat.ui.ActionButton
import app.localchat.ui.EmptyState
import app.localchat.ui.FilterField
import app.localchat.ui.Group
import app.localchat.ui.Hint
import app.localchat.ui.Item
import app.localchat.ui.ListHeader
import app.localchat.ui.ListPadding
import app.localchat.ui.OneOf
import app.localchat.ui.Section
import app.localchat.ui.SideButton
import app.localchat.ui.Status
import app.localchat.ui.Tray
import app.localchat.ui.WhileSeen
import app.localchat.ui.amount
import app.localchat.ui.group
import app.localchat.ui.rememberRemote
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.job

/** How often the server is asked how far its jobs are: while some run, and otherwise (one may start elsewhere). */
private const val BUSY_MS = 1_000L
private const val IDLE_MS = 5_000L

/**
 * What the server installs or removes now, read from it for as long as a screen shows it, whoever
 * started it. [finished] counts up whenever one is done: it is installed, or removed.
 */
class Jobs(private val http: Http) {
    var all by mutableStateOf(emptyList<ModelJob>()); private set
    var finished by mutableIntStateOf(0); private set
    val busy get() = all.any { it.error.isEmpty() }

    /** Reads them; when that fails (the connection dropped for a moment, or the server keeps no such list) the last ones stay. */
    suspend fun read() {
        val before = all
        all = try {
            Models.jobs(http)
        } catch (left: CancellationException) {
            throw left
        } catch (_: Exception) {
            return
        }
        if (before.any { job -> job.error.isEmpty() && all.none { it.id == job.id } }) finished++
    }

    fun has(model: String) = all.any { it.model == model && it.error.isEmpty() }
}

/** The server's [Jobs], followed while the screen is looked at. */
@Composable
private fun rememberJobs(http: Http): Jobs = remember(http) { Jobs(http) }.also { jobs -> WhileSeen(jobs, { if (jobs.busy) BUSY_MS else IDLE_MS }, jobs::read) }

/** The installed models; each has a page of its own. */
@Composable
fun ModelsScreen(http: Http, onOpen: (Page) -> Unit, onBack: () -> Unit) {
    val jobs = rememberJobs(http)
    val remote = rememberRemote { Models.detailed(http).also { jobs.read() } }
    var filter by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(jobs.finished) { if (jobs.finished > 0) remote.reload() }
    Section(tr("Models"), onBack, remote, actions = {
        IconButton(onClick = { remote.act { Models.reloadAll(http) } }) { Icon(Icons.Outlined.Refresh, tr("Read model files again")) }
    }, button = { ActionButton(tr("Add a model"), Icons.Outlined.Add) { onOpen(Page(Place.ADD_MODEL)) } }) {
        val models = remote.data.orEmpty()
        if (remote.data != null && models.isEmpty() && jobs.all.isEmpty()) EmptyState(Icons.Outlined.Memory, tr("No models installed yet."))
        LazyColumn(contentPadding = ListPadding) {
            jobs(jobs.all, tr("Models")) { work -> remote.act { work(http) } }
            if (models.size > 5) item { FilterField(filter, { filter = it }, tr("Find a model")) }
            group(models.filter { it.id.contains(filter, ignoreCase = true) }, key = InstalledModel::id) { model ->
                Item(model.id, if (model.disabled) Icons.Outlined.Block else Icons.Outlined.Memory, state(model), onClick = { onOpen(Page(Place.MODEL, model.id)) })
            }
        }
    }
}

/** A model's state in words: in memory, kept loaded, switched off, and what it can do. */
private fun state(model: InstalledModel) = listOfNotNull(
    tr("Off").takeIf { model.disabled },
    tr("In memory").takeIf { model.loaded },
    tr("Kept loaded").takeIf { model.pinned },
    model.uses.take(3).joinToString(", ").takeIf(String::isNotBlank),
    model.backend.takeIf(String::isNotBlank),
).joinToString(" · ")

/** What the server is installing or removing, at the top of a list whose own entries come under [next]. */
private fun LazyListScope.jobs(jobs: List<ModelJob>, next: String, act: (suspend (Http) -> Unit) -> Unit) {
    if (jobs.isEmpty()) return
    item(key = "jobs") { ListHeader(tr("On its way")) }
    items(jobs, key = { "job " + it.id }) { JobItem(it, act) }
    item(key = "rest") { ListHeader(next) }
}

/** One job: the model, how far it is or why it failed, and what can be done about it. */
@Composable
private fun JobItem(job: ModelJob, act: (suspend (Http) -> Unit) -> Unit) = Column {
    val failed = job.error.isNotEmpty()
    val state = when {
        failed -> if (job.removing) tr("Couldn't remove it: {}", job.error) else tr("Couldn't install it: {}", job.error)
        job.queued -> tr("Waiting to start")
        job.removing -> tr("Removing")
        job.total > 0 -> tr("Downloading · {}% · {} of {}", job.progress, amount(job.bytes), amount(job.total))
        else -> tr("Installing · {}%", job.progress)
    }
    Item(job.name, if (failed) Icons.Outlined.ErrorOutline else Icons.Outlined.Download, state, trailing = {
        Row {
            if (failed && !job.removing) IconButton(onClick = { act { Models.retry(it, job) } }) { Icon(Icons.Outlined.Refresh, tr("Try {} again", job.name)) }
            if (!failed && job.cancellable && job.total > 0) IconButton(onClick = { act { Models.pause(it, job) } }) { Icon(Icons.Outlined.Pause, tr("Pause {}: installing it again goes on from there", job.name)) }
            if (failed || job.cancellable) IconButton(onClick = { act { Models.end(it, job) } }) { Icon(Icons.Outlined.Close, if (failed) tr("Dismiss {}", job.name) else tr("Cancel {}", job.name)) }
        }
    })
    if (!failed && !job.queued) LinearProgressIndicator(progress = { job.progress / 100f }, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp))
}

/** Kinds of models, by the tags the gallery gives them. */
private enum class Kind(private val words: String, vararg val tags: String) {
    FITS("Fits my server"), CHAT("Chat", "llm", "chat"), PICTURES("Pictures", "text-to-image", "image-generation", "stablediffusion", "flux"),
    SPEECH("Speech", "tts", "stt", "asr", "text-to-speech", "speech-to-text", "audio"), VISION("Vision", "vision", "multimodal", "vlm");

    val label get() = tr(words)
}

/** Models to add: what suits the server, the gallery, and what the server finds elsewhere. */
@Composable
fun AddModelScreen(http: Http, onOpen: (Page) -> Unit, onBack: () -> Unit) {
    val jobs = rememberJobs(http)
    val remote = rememberRemote { Models.gallery(http) to optional(null) { Models.recommended(http) } }
    var words by rememberSaveable { mutableStateOf("") }
    var kind by rememberSaveable { mutableStateOf(Kind.FITS) }
    var asked by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(jobs.finished) { if (jobs.finished > 0) remote.reload() }
    val install = { id: String -> remote.act { Models.install(http, id); jobs.read() }; Unit }
    val free = { id: String -> !remote.busy && !jobs.has(id) }
    Section(tr("Add a model"), onBack, remote) {
        val (gallery, best) = remote.data ?: (emptyList<GalleryModel>() to null)
        val fitting = kind == Kind.FITS && words.isBlank() && best != null && best.picks.isNotEmpty()
        val shown = gallery.filter { model ->
            if (words.isNotBlank()) model.name.contains(words.trim(), ignoreCase = true) else kind == Kind.FITS || model.tags.any { it.lowercase() in kind.tags }
        }
        LazyColumn(contentPadding = ListPadding) {
            item { FilterField(words, { words = it }, tr("Search the gallery, Hugging Face, Ollama")) }
            if (words.isBlank()) item { OneOf(Kind.entries.map { it to it.label }, kind, { kind = it }) }
            jobs(jobs.all, tr("Models")) { work -> remote.act { work(http); jobs.read() } }
            if (fitting) {
                item { ListHeader(if (best.memory > 0) tr("Recommended for {}", amount(best.memory)) else tr("Recommended")) }
                group(best.picks, key = Pick::id) { PickItem(it, free(it.id)) { install(it.id) } }
            }
            if (words.isBlank()) item { OtherWays(onOpen) }
            else item(key = "elsewhere") {
                if (asked == words.trim()) key(asked) { Elsewhere(http, asked, onOpen) }
                else TextButton(onClick = { asked = words.trim() }) { Text(tr("Also search Hugging Face and Ollama")) }
            }
            if (!fitting) items(shown, key = GalleryModel::id) { Box(Modifier.padding(vertical = 4.dp)) { GalleryCard(it, free(it.id)) { install(it.id) } } }
        }
    }
}

@Composable
private fun PickItem(pick: Pick, free: Boolean, onInstall: () -> Unit) {
    val fits = when (pick.fit) { "fits" -> tr("fits"); "tight" -> tr("just fits"); "does_not_fit" -> tr("too big"); else -> "" }
    Item(pick.name, Icons.Outlined.Memory, listOf(amount(pick.bytes), tr("needs {}", amount(pick.memory)).takeIf { pick.memory > 0 }.orEmpty(), fits).filter(String::isNotEmpty).joinToString(" · ")) {
        if (pick.installed) Text(tr("Installed"), color = MaterialTheme.colorScheme.primary) else TextButton(onClick = onInstall, enabled = free) { Text(tr("Install")) }
    }
}

@Composable
private fun OtherWays(onOpen: (Page) -> Unit) = Column {
    ListHeader(tr("Other ways"))
    Group {
        Item(tr("Paste a link"), Icons.Outlined.Link, tr("Hugging Face, Ollama, OCI or a file address"), onClick = { onOpen(Page(Place.ADD_BY_LINK)) })
        Item(tr("Use models of another server"), Icons.Outlined.Dns, tr("LocalAI, OpenAI-like or cloud"), onClick = { onOpen(Page(Place.FAR_SERVERS)) })
    }
}

/** What the server found for [words] outside its gallery. */
@Composable
private fun Elsewhere(http: Http, words: String, onOpen: (Page) -> Unit) {
    val remote = rememberRemote { Adding.search(http, words) }
    Column {
        Status(remote)
        val (found, trouble) = remote.data ?: return@Column
        ListHeader(tr("Found elsewhere"))
        if (found.isEmpty()) Hint(tr("Nothing was found there."))
        Group(found) {
            val about = listOf(it.from, if (it.bytes > 0) amount(it.bytes) else "", if (it.downloads > 0) tr("{} downloads", short(it.downloads)) else "", if (it.installed) "installed" else "")
            Item(it.title, Icons.Outlined.TravelExplore, about.filter(String::isNotEmpty).joinToString(" · "), onClick = { onOpen(Page(Place.ADD_BY_LINK, it.link)) })
        }
        if (trouble.isNotEmpty()) Hint(trouble)
        ListHeader(tr("In the gallery"))
    }
}

/** One gallery model: name, size, description, and Install (or a mark when it is installed). */
@Composable
private fun GalleryCard(model: GalleryModel, free: Boolean, onInstall: () -> Unit) = Tray {
    Text(model.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    if (model.description.isNotBlank()) {
        Text(model.description, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 3, overflow = TextOverflow.Ellipsis)
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(model.size, Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (model.installed) Text(tr("Installed"), color = MaterialTheme.colorScheme.primary) else SideButton(tr("Install"), Icons.Outlined.Download, enabled = free, onClick = onInstall)
    }
}
