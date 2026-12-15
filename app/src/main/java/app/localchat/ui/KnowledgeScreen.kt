package app.localchat.ui

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import app.localchat.Knowledge
import app.localchat.ServerConfig

/** The knowledge base: collections of documents that chats and agents search. */
@Composable
fun KnowledgeScreen(config: ServerConfig, dock: @Composable () -> Unit) {
    val remote = rememberRemote { Knowledge.collections(config) }
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    var naming by remember { mutableStateOf(false) }
    open?.let { name ->
        Collection(config, name, onBack = { open = null; remote.reload() })
        return
    }
    Section("Knowledge", remote = remote, dock = dock, button = {
        ExtendedFloatingActionButton(onClick = { naming = true }, icon = { Icon(Icons.Outlined.Add, null) }, text = { Text("New collection") })
    }) {
        if (remote.data?.isEmpty() == true) EmptyState(Icons.AutoMirrored.Outlined.MenuBook, "Collections hold documents that chats and agents can search. Make one, then upload files to it.")
        LazyColumn(contentPadding = ListPadding) {
            items(remote.data.orEmpty()) { name ->
                Item(name, Icons.Outlined.FolderOpen, onClick = { open = name }, trailing = { DeleteButton(name) { remote.act { Knowledge.delete(config, name) } } })
            }
        }
    }
    if (naming) {
        AskText("New collection", "Name", Icons.Outlined.CreateNewFolder, onDismiss = { naming = false }, onDone = { name ->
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
    val search = { remote.act { hits = Knowledge.search(config, name, query) } }
    Section(name, onBack, remote, button = {
        ExtendedFloatingActionButton(onClick = { picker.launch(arrayOf("*/*")) }, icon = { Icon(Icons.Outlined.UploadFile, null) }, text = { Text("Upload") })
    }) {
        OutlinedTextField(
            query, { query = it },
            label = { Text("Search this collection") },
            leadingIcon = { Icon(Icons.Outlined.Search, null) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { if (query.isNotBlank()) search() }),
            modifier = Modifier.fillMaxWidth().padding(16.dp),
        )
        LazyColumn(contentPadding = ListPadding, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            items(hits) { hit ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                ) { Text(hit, Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium) }
            }
            item { Text("Documents", Modifier.padding(horizontal = 4.dp, vertical = 12.dp), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary) }
            items(remote.data.orEmpty()) { entry ->
                Item(entry, Icons.Outlined.Description, trailing = { DeleteButton(entry) { remote.act { Knowledge.deleteEntry(config, name, entry) } } })
            }
        }
    }
}

/** The file name the document picker reports, for the server to keep. */
private fun displayName(resolver: ContentResolver, uri: Uri): String =
    resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
        cursor.takeIf { it.moveToFirst() }?.getString(0)
    } ?: uri.lastPathSegment.orEmpty().ifBlank { "document" }
