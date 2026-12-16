package app.localchat.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Eject
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.ToggleOff
import androidx.compose.material.icons.outlined.ToggleOn
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.IconButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.vector.ImageVector
import app.localchat.InstalledModel
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.localchat.GalleryModel
import app.localchat.Models
import app.localchat.ServerConfig

/** Installed models, and the gallery to install more from. */
@Composable
fun ModelsScreen(config: ServerConfig, dock: @Composable () -> Unit) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val installed = rememberRemote { Models.detailed(config) }
    LaunchedEffect(tab) { if (tab == 0 && installed.data != null) installed.reload() }
    Section("Models", dock = dock, actions = {
        IconButton(onClick = { installed.act { Models.reloadAll(config) } }) { Icon(Icons.Outlined.Refresh, "Read model files again") }
    }) {
        PrimaryTabRow(selectedTabIndex = tab) {
            Tab(tab == 0, onClick = { tab = 0 }, text = { Text("Installed") }, icon = { Icon(Icons.Outlined.Inventory2, null) })
            Tab(tab == 1, onClick = { tab = 1 }, text = { Text("Gallery") }, icon = { Icon(Icons.Outlined.Explore, null) })
        }
        if (tab == 0) Installed(config, installed) else Gallery(config)
    }
}

@Composable
private fun Installed(config: ServerConfig, remote: Remote<List<InstalledModel>>) {
    var filter by rememberSaveable { mutableStateOf("") }
    Status(remote)
    if (remote.data?.isEmpty() == true) EmptyState(Icons.Outlined.Memory, "No models installed yet. Find one in the Gallery tab.")
    LazyColumn(contentPadding = ListPadding) {
        if (remote.data.orEmpty().size > 5) item { FilterField(filter, { filter = it }, "Find a model") }
        items(remote.data.orEmpty().filter { it.id.contains(filter, ignoreCase = true) }, key = { it.id }) { model ->
            Item(model.id, if (model.disabled) Icons.Outlined.Block else Icons.Outlined.Memory, state(model), trailing = { ModelMenu(config, model, remote) })
        }
    }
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
private fun ModelMenu(config: ServerConfig, model: InstalledModel, remote: Remote<List<InstalledModel>>) {
    var menu by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, "More for ${model.id}") }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            val item = @Composable { label: String, icon: ImageVector, action: suspend () -> Unit ->
                DropdownMenuItem(text = { Text(label) }, leadingIcon = { Icon(icon, null) }, onClick = { menu = false; remote.act { action() } })
            }
            if (!model.disabled) {
                if (model.loaded) item("Unload from memory", Icons.Outlined.Eject) { Models.unload(config, model.id) }
                else item("Load now", Icons.Outlined.PlayArrow) { Models.load(config, model.id) }
                if (model.pinned) item("Stop keeping loaded", Icons.Outlined.PushPin) { Models.setPinned(config, model.id, false) }
                else item("Keep loaded", Icons.Outlined.PushPin) { Models.setPinned(config, model.id, true) }
            }
            item(if (model.disabled) "Turn on" else "Turn off", if (model.disabled) Icons.Outlined.ToggleOn else Icons.Outlined.ToggleOff) { Models.setEnabled(config, model.id, model.disabled) }
            DropdownMenuItem(text = { Text("Delete") }, leadingIcon = { Icon(Icons.Outlined.Delete, null) }, onClick = { menu = false; deleting = true })
        }
    }
    if (deleting) Confirm("Delete ${model.id}?", "This removes the model and its files from the server.", "Delete", onConfirm = { deleting = false; remote.act { Models.remove(config, model.id) } }, onDismiss = { deleting = false })
}

@Composable
private fun Gallery(config: ServerConfig) {
    val remote = rememberRemote { Models.gallery(config) }
    var query by rememberSaveable { mutableStateOf("") }
    var installing by rememberSaveable { mutableStateOf("") }
    var progress by rememberSaveable { mutableFloatStateOf(0f) }
    Status(remote)
    if (installing.isNotEmpty() && remote.busy) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            Text("Installing $installing: ${progress.toInt()}%", style = MaterialTheme.typography.labelLarge)
            LinearProgressIndicator(progress = { progress / 100 }, modifier = Modifier.fillMaxWidth().padding(top = 4.dp))
        }
    }
    OutlinedTextField(
        query, { query = it },
        label = { Text("Search the gallery") },
        leadingIcon = { Icon(Icons.Outlined.Search, null) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth().padding(16.dp),
    )
    LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        items(remote.data.orEmpty().filter { query.isBlank() || it.name.contains(query, ignoreCase = true) }, key = { it.id }) { model ->
            GalleryCard(model, installEnabled = !remote.busy) {
                installing = model.name
                remote.act { Models.install(config, model.id) { progress = it.toFloat() } }
            }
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
