package app.localchat.ui

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import app.localchat.Knowledge
import app.localchat.R
import app.localchat.ServerConfig

/** The knowledge base: collections of documents that chats and agents search. */
@Composable
fun KnowledgeScreen(config: ServerConfig, onBack: () -> Unit) {
    val remote = rememberRemote { Knowledge.collections(config) }
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    var naming by remember { mutableStateOf(false) }
    open?.let { name ->
        Collection(config, name, onBack = { open = null; remote.reload() })
        return
    }
    Section("Knowledge", onBack, remote, actions = {
        IconButton(onClick = { naming = true }) { Icon(painterResource(R.drawable.ic_add), "New collection") }
    }) {
        if (remote.data?.isEmpty() == true) Text("No collections yet. Tap + to make one.", Modifier.padding(16.dp))
        LazyColumn {
            items(remote.data.orEmpty()) { name ->
                Item(name, onClick = { open = name }, trailing = { DeleteButton(name) { remote.act { Knowledge.delete(config, name) } } })
            }
        }
    }
    if (naming) {
        AskText("New collection", "Name", onDismiss = { naming = false }, onDone = { name ->
            naming = false
            remote.act { Knowledge.create(config, name) }
        })
    }
}

/** One collection: its documents, uploading more, and searching it. */
@Composable
private fun Collection(config: ServerConfig, name: String, onBack: () -> Unit) {
    val resolver = LocalContext.current.contentResolver
    val remote = rememberRemote { Knowledge.entries(config, name) }
    var query by rememberSaveable { mutableStateOf("") }
    var hits by remember { mutableStateOf(emptyList<String>()) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        remote.act { uris.forEach { uri -> Knowledge.upload(config, name, displayName(resolver, uri), resolver.openInputStream(uri)!!) } }
    }
    Section(name, onBack, remote, actions = {
        TextButton(onClick = { picker.launch(arrayOf("*/*")) }, enabled = !remote.busy) { Text("Upload") }
    }) {
        OutlinedTextField(
            query, { query = it },
            label = { Text("Search this collection") },
            singleLine = true,
            trailingIcon = { TextButton(onClick = { remote.act { hits = Knowledge.search(config, name, query) } }, enabled = query.isNotBlank()) { Text("Go") } },
            modifier = Modifier.fillMaxWidth().padding(16.dp),
        )
        LazyColumn {
            items(hits) { Text(it, Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium) }
            item { Text("Documents", Modifier.padding(16.dp), style = MaterialTheme.typography.labelLarge) }
            items(remote.data.orEmpty()) { entry ->
                Item(entry, trailing = { DeleteButton(entry) { remote.act { Knowledge.deleteEntry(config, name, entry) } } })
            }
        }
    }
}

/** The file name the document picker reports, for the server to keep. */
private fun displayName(resolver: android.content.ContentResolver, uri: Uri): String =
    resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
        cursor.takeIf { it.moveToFirst() }?.getString(0)
    } ?: uri.lastPathSegment.orEmpty().ifBlank { "document" }
