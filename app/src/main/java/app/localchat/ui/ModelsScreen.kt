package app.localchat.ui

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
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
    Section("Models", dock = dock) {
        PrimaryTabRow(selectedTabIndex = tab) {
            Tab(tab == 0, onClick = { tab = 0 }, text = { Text("Installed") }, icon = { Icon(Icons.Outlined.Inventory2, null) })
            Tab(tab == 1, onClick = { tab = 1 }, text = { Text("Gallery") }, icon = { Icon(Icons.Outlined.Explore, null) })
        }
        if (tab == 0) Installed(config) else Gallery(config)
    }
}

@Composable
private fun Installed(config: ServerConfig) {
    val remote = rememberRemote { Models.installed(config) }
    Status(remote)
    if (remote.data?.isEmpty() == true) EmptyState(Icons.Outlined.Memory, "No models installed yet. Find one in the Gallery tab.")
    LazyColumn(contentPadding = ListPadding) {
        items(remote.data.orEmpty()) { name ->
            Item(name, Icons.Outlined.Memory, trailing = { DeleteButton(name) { remote.act { Models.remove(config, name) } } })
        }
    }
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
