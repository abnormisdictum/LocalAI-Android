package app.localchat.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.localchat.Models
import app.localchat.ServerConfig

/** Installed models, and the gallery to install more from. */
@Composable
fun ModelsScreen(config: ServerConfig, onBack: () -> Unit) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    Section("Models", onBack) {
        PrimaryTabRow(selectedTabIndex = tab) {
            Tab(tab == 0, onClick = { tab = 0 }, text = { Text("Installed") })
            Tab(tab == 1, onClick = { tab = 1 }, text = { Text("Gallery") })
        }
        if (tab == 0) Installed(config) else Gallery(config)
    }
}

@Composable
private fun Installed(config: ServerConfig) {
    val remote = rememberRemote { Models.installed(config) }
    Status(remote)
    LazyColumn {
        items(remote.data.orEmpty()) { name ->
            Item(name, trailing = { DeleteButton(name) { remote.act { Models.remove(config, name) } } })
        }
    }
}

@Composable
private fun Gallery(config: ServerConfig) {
    val remote = rememberRemote { Models.gallery(config) }
    var query by rememberSaveable { mutableStateOf("") }
    var progress by rememberSaveable { mutableStateOf("") }
    Status(remote)
    if (progress.isNotEmpty()) Text(progress, Modifier.padding(horizontal = 16.dp))
    OutlinedTextField(query, { query = it }, label = { Text("Search the gallery") }, singleLine = true, modifier = Modifier.fillMaxWidth().padding(16.dp))
    LazyColumn {
        items(remote.data.orEmpty().filter { query.isBlank() || it.name.contains(query, ignoreCase = true) }, key = { it.id }) { model ->
            Item(model.name, listOf(model.size, model.description).filter(String::isNotBlank).joinToString(" · "), trailing = {
                if (model.installed) {
                    Text("Installed")
                } else {
                    TextButton(enabled = !remote.busy, onClick = {
                        remote.act { Models.install(config, model.id) { progress = "Installing ${model.name}: ${it.toInt()}%" } }
                    }) { Text("Install") }
                }
            })
        }
    }
}
