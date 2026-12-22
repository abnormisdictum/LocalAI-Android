package app.localchat.server

import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Eject
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.ToggleOff
import androidx.compose.material.icons.outlined.ToggleOn
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.localchat.core.Http
import app.localchat.ui.Confirm
import app.localchat.ui.EmptyState
import app.localchat.ui.FilterField
import app.localchat.ui.Item
import app.localchat.ui.ListHeader
import app.localchat.ui.ListPadding
import app.localchat.ui.Remote
import app.localchat.ui.Section
import app.localchat.ui.Status
import app.localchat.ui.rememberRemote
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

/** How often the server is asked how far its jobs are: while some run, and otherwise (one may start elsewhere). */
private const val BUSY_MS = 1_000L
private const val IDLE_MS = 5_000L

/**
 * Installed models, and the gallery to install more from. Installs and removals run on the server, so
 * they are read from it for as long as this screen is looked at, whoever started them.
 */
@Composable
fun ModelsScreen(http: Http, onBack: () -> Unit) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var jobs by remember { mutableStateOf(emptyList<ModelJob>()) }
    var finished by remember { mutableIntStateOf(0) }
    val readJobs = suspend { jobs = readJobs(http, jobs) }
    val installed = rememberRemote { Models.detailed(http).also { readJobs() } }
    LaunchedEffect(finished) { if (finished > 0) installed.reload() }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                delay(if (jobs.any { it.error.isEmpty() }) BUSY_MS else IDLE_MS)
                val before = jobs
                readJobs()
                // What is gone is done: it is installed, or removed.
                if (before.any { job -> job.error.isEmpty() && jobs.none { it.id == job.id } }) finished++
            }
        }
    }
    Section("Models", onBack = onBack, actions = {
        IconButton(onClick = { installed.act { Models.reloadAll(http) } }) { Icon(Icons.Outlined.Refresh, "Read model files again") }
    }) {
        PrimaryTabRow(selectedTabIndex = tab) {
            Tab(tab == 0, onClick = { tab = 0 }, text = { Text("Installed") }, icon = { Icon(Icons.Outlined.Inventory2, null) })
            Tab(tab == 1, onClick = { tab = 1 }, text = { Text("Gallery") }, icon = { Icon(Icons.Outlined.Explore, null) })
        }
        if (tab == 0) Installed(http, installed, jobs) else Gallery(http, jobs, finished, readJobs)
    }
}

/** The server's jobs now; [last] when they can't be read (the connection dropped for a moment, or the server keeps no such list). */
private suspend fun readJobs(http: Http, last: List<ModelJob>) = try {
    Models.jobs(http)
} catch (left: CancellationException) {
    throw left
} catch (_: Exception) {
    last
}

@Composable
private fun Installed(http: Http, remote: Remote<List<InstalledModel>>, jobs: List<ModelJob>) {
    var filter by rememberSaveable { mutableStateOf("") }
    Status(remote)
    if (remote.data?.isEmpty() == true && jobs.isEmpty()) EmptyState(Icons.Outlined.Memory, "No models installed yet. Find one in the Gallery tab.")
    LazyColumn(contentPadding = ListPadding) {
        jobs(jobs) { job -> remote.act { Models.end(http, job) } }
        if (remote.data.orEmpty().size > 5) item { FilterField(filter, { filter = it }, "Find a model") }
        items(remote.data.orEmpty().filter { it.id.contains(filter, ignoreCase = true) }, key = { it.id }) { model ->
            Item(model.id, if (model.disabled) Icons.Outlined.Block else Icons.Outlined.Memory, state(model), trailing = { ModelMenu(http, model, remote) })
        }
    }
}

/** What the server is installing or removing, at the top of a list; [onEnd] stops a job or takes away a failed one. */
private fun LazyListScope.jobs(jobs: List<ModelJob>, onEnd: (ModelJob) -> Unit) {
    if (jobs.isEmpty()) return
    item(key = "jobs") { ListHeader("On its way") }
    items(jobs, key = { "job " + it.id }) { JobItem(it) { onEnd(it) } }
    item(key = "rest") { ListHeader("Models") }
}

/** One job: the model, how far it is or why it failed, and a button to stop it or take it away. */
@Composable
private fun JobItem(job: ModelJob, onEnd: () -> Unit) = Column {
    val context = LocalContext.current
    val size = { bytes: Long -> Formatter.formatShortFileSize(context, bytes) }
    val failed = job.error.isNotEmpty()
    val state = when {
        failed -> (if (job.removing) "Couldn't remove it: " else "Couldn't install it: ") + job.error
        job.queued -> "Waiting to start"
        job.removing -> "Removing"
        job.total > 0 -> "Downloading · ${job.progress}% · ${size(job.bytes)} of ${size(job.total)}"
        else -> "Installing · ${job.progress}%"
    }
    Item(job.name, if (failed) Icons.Outlined.ErrorOutline else Icons.Outlined.Download, state, trailing = {
        if (failed || job.cancellable) IconButton(onClick = onEnd) { Icon(Icons.Outlined.Close, if (failed) "Dismiss ${job.name}" else "Cancel ${job.name}") }
    })
    if (!failed && !job.queued) LinearProgressIndicator(progress = { job.progress / 100f }, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp))
}

/** A model's state in words: in memory, kept loaded, switched off, and what it can do. */
private fun state(model: InstalledModel) = listOfNotNull(
    "Off".takeIf { model.disabled },
    "In memory".takeIf { model.loaded },
    "Kept loaded".takeIf { model.pinned },
    model.capabilities.take(3).joinToString(", ").takeIf(String::isNotBlank),
    model.backend.takeIf(String::isNotBlank),
).joinToString(" · ")

/** The ⋮ menu of an installed model: load or unload, keep loaded, switch off, delete. */
@Composable
private fun ModelMenu(http: Http, model: InstalledModel, remote: Remote<List<InstalledModel>>) {
    var menu by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, "More for ${model.id}") }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            val item = @Composable { label: String, icon: ImageVector, action: suspend () -> Unit ->
                DropdownMenuItem(text = { Text(label) }, leadingIcon = { Icon(icon, null) }, onClick = { menu = false; remote.act { action() } })
            }
            if (!model.disabled) {
                if (model.loaded) item("Unload from memory", Icons.Outlined.Eject) { Models.unload(http, model.id) }
                else item("Load now", Icons.Outlined.PlayArrow) { Models.load(http, model.id) }
                if (model.pinned) item("Stop keeping loaded", Icons.Outlined.PushPin) { Models.setPinned(http, model.id, false) }
                else item("Keep loaded", Icons.Outlined.PushPin) { Models.setPinned(http, model.id, true) }
            }
            item(if (model.disabled) "Turn on" else "Turn off", if (model.disabled) Icons.Outlined.ToggleOn else Icons.Outlined.ToggleOff) { Models.setEnabled(http, model.id, model.disabled) }
            DropdownMenuItem(text = { Text("Delete") }, leadingIcon = { Icon(Icons.Outlined.Delete, null) }, onClick = { menu = false; deleting = true })
        }
    }
    if (deleting) Confirm("Delete ${model.id}?", "This removes the model and its files from the server.", "Delete", onConfirm = { deleting = false; remote.act { Models.remove(http, model.id) } }, onDismiss = { deleting = false })
}

@Composable
private fun Gallery(http: Http, jobs: List<ModelJob>, finished: Int, readJobs: suspend () -> Unit) {
    val remote = rememberRemote { Models.gallery(http).also { readJobs() } }
    LaunchedEffect(finished) { if (remote.data != null) remote.reload() }
    var query by rememberSaveable { mutableStateOf("") }
    val going = jobs.filter { it.error.isEmpty() }.map(ModelJob::model)
    Status(remote)
    OutlinedTextField(
        query, { query = it },
        label = { Text("Search the gallery") },
        leadingIcon = { Icon(Icons.Outlined.Search, null) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth().padding(16.dp),
    )
    LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        jobs(jobs) { job -> remote.act { Models.end(http, job) } }
        items(remote.data.orEmpty().filter { query.isBlank() || it.name.contains(query, ignoreCase = true) }, key = { it.id }) { model ->
            GalleryCard(model, installEnabled = !remote.busy && model.id !in going) { remote.act { Models.install(http, model.id) } }
        }
    }
}

/** One gallery model: name, size, description, and Install (or a mark when it is installed). */
@Composable
private fun GalleryCard(model: GalleryModel, installEnabled: Boolean, onInstall: () -> Unit) = ElevatedCard(Modifier.fillMaxWidth()) {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(model.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (model.description.isNotBlank()) {
            Text(model.description, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (model.size.isNotBlank()) {
                AssistChip(onClick = {}, label = { Text(model.size) }, leadingIcon = { Icon(Icons.Outlined.Storage, null, Modifier.size(AssistChipDefaults.IconSize)) })
            }
            Spacer(Modifier.weight(1f))
            if (model.installed) {
                Icon(Icons.Outlined.CheckCircle, null, tint = MaterialTheme.colorScheme.primary)
                Text("Installed", color = MaterialTheme.colorScheme.primary)
            } else {
                FilledTonalButton(onClick = onInstall, enabled = installEnabled) {
                    Icon(Icons.Outlined.Download, null, Modifier.size(ButtonDefaults.IconSize))
                    Text("Install", Modifier.padding(start = ButtonDefaults.IconSpacing))
                }
            }
        }
    }
}
