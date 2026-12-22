package app.localchat.knowledge

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.FolderShared
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.TravelExplore
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.localchat.chat.pending
import app.localchat.core.Http
import app.localchat.core.Page
import app.localchat.core.Place
import app.localchat.core.tr
import app.localchat.files.Adding
import app.localchat.files.Uploads
import app.localchat.files.what
import app.localchat.projects.chats
import app.localchat.ui.ActionButton
import app.localchat.ui.AskText
import app.localchat.ui.Confirm
import app.localchat.ui.DeleteButton
import app.localchat.ui.EmptyState
import app.localchat.ui.ErrorBanner
import app.localchat.ui.Field
import app.localchat.ui.FilterField
import app.localchat.ui.Hint
import app.localchat.ui.Item
import app.localchat.ui.ListHeader
import app.localchat.ui.ListPadding
import app.localchat.ui.LocalAccess
import app.localchat.ui.Remote
import app.localchat.ui.Section
import app.localchat.ui.Status
import app.localchat.ui.rememberRemote

/** An open collection: its address, the name to show, and whether you may change it (viewers of a shared one may not). */
private data class Opened(val name: String, val title: String, val canEdit: Boolean) {
    constructor(page: Page) : this(page.name, page.names.getOrElse(1) { page.name }, page.names.getOrNull(2) != VIEWER)
}

/** Marks the page of a shared collection that may only be read. */
private const val VIEWER = "viewer"

/** The knowledge base: your collections and those shared with you, with search warnings from the server. */
@Composable
fun KnowledgeScreen(http: Http, go: (Page) -> Unit, onBack: () -> Unit) {
    val remote = rememberRemote { Knowledge.library(http) }
    var naming by remember { mutableStateOf(false) }
    var filter by rememberSaveable { mutableStateOf("") }
    val library = remote.data ?: Library(emptyList())
    Section(tr("Knowledge"), onBack = onBack, remote = remote, button = {
        ActionButton(tr("New collection"), Icons.Outlined.Add) { naming = true }
    }) {
        if (remote.data != null && library.collections.isEmpty() && library.shared.isEmpty()) {
            EmptyState(Icons.AutoMirrored.Outlined.MenuBook, tr("Collections hold documents and web pages that chats and agents can search. Make one, then add files or web pages to it."))
        }
        LazyColumn(contentPadding = ListPadding) {
            item { SearchNotes(library) }
            if (library.collections.size + library.shared.size > 4) item { FilterField(filter, { filter = it }, tr("Find a collection")) }
            val mine = library.collections.filter { it.contains(filter, ignoreCase = true) }
            val shared = library.shared.filter { it.title.contains(filter, ignoreCase = true) }
            if (shared.isNotEmpty() && mine.isNotEmpty()) item { ListHeader(tr("Yours")) }
            items(mine) { name ->
                Item(name, Icons.Outlined.FolderOpen, onClick = { go(Page(Place.COLLECTION, name)) }, trailing = {
                    CollectionMenu(name, onReset = { remote.act { Knowledge.reset(http, name) } }, onDelete = { remote.act { Knowledge.delete(http, name) } })
                })
            }
            if (shared.isNotEmpty()) item { ListHeader(tr("Shared with you")) }
            items(shared) { item -> SharedItem(item) { go(Page(Place.COLLECTION, item.name, item.title, item.role)) } }
        }
    }
    if (naming) {
        AskText(tr("New collection"), tr("Name"), Icons.Outlined.CreateNewFolder, onDismiss = { naming = false }, onDone = { name ->
            naming = false
            remote.act { Knowledge.create(http, name) }
        })
    }
}

/** Warns when searching can't work yet, and says how this server searches. */
@Composable
private fun SearchNotes(library: Library) = Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 8.dp)) {
    if (!library.embeddingInstalled) {
        Notice(
            Icons.Outlined.WarningAmber,
            if (library.embeddingModel.isBlank()) tr("No search model is set on the server, so collections can't be searched yet. An administrator can set one in Server settings.")
            else tr("Searching needs the model \"{}\", which isn't installed. ", library.embeddingModel) +
                if (LocalAccess.current.admin) tr("Install it from Models.") else tr("Ask an administrator to install it."),
        )
    }
    when (library.searchMode) {
        "hybrid" -> Hint(tr("Search finds passages by meaning and by matching words."))
        "semantic" -> Hint(tr("Search finds passages by meaning, even when the words differ."))
    }
}

/** A shared collection: whose it is, and whether you may change it. */
@Composable
private fun SharedItem(item: SharedCollection, onClick: () -> Unit) =
    Item(item.title, Icons.Outlined.FolderShared, listOf(item.owner.takeIf(String::isNotBlank)?.let { tr("From {}", it) }, if (item.role == "editor") tr("Can edit") else tr("View only")).filterNotNull().joinToString(" · "), onClick)

/** The ⋮ menu of a collection: empty it or delete it, each after asking. */
@Composable
private fun CollectionMenu(name: String, onReset: () -> Unit, onDelete: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    var asking by remember { mutableStateOf<String?>(null) }
    Box {
        IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, tr("More for {}", name)) }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(text = { Text(tr("Empty collection")) }, leadingIcon = { Icon(Icons.Outlined.CleaningServices, null) }, onClick = { menu = false; asking = "empty" })
            DropdownMenuItem(text = { Text(tr("Delete collection")) }, leadingIcon = { Icon(Icons.Outlined.Delete, null) }, onClick = { menu = false; asking = "delete" })
        }
    }
    asking?.let { what ->
        Confirm(
            title = if (what == "empty") tr("Empty {}?", name) else tr("Delete {}?", name),
            text = if (what == "empty") tr("This removes every document from the collection on the server. The collection and its web pages stay.") else tr("This removes the collection and all its documents from the server."),
            action = if (what == "empty") tr("Empty") else tr("Delete"),
            onConfirm = { asking = null; if (what == "empty") onReset() else onDelete() },
            onDismiss = { asking = null },
        )
    }
}

/** One collection in three tabs: its documents, the web pages it follows, and a search to try it. */
@Composable
fun CollectionScreen(http: Http, page: Page, uploads: Uploads, onBack: () -> Unit) {
    val opened = Opened(page)
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val resolver = LocalContext.current.contentResolver
    val documents = rememberRemote { Knowledge.entries(http, opened.name) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        uploads.add(opened.name, uris.map(resolver::pending), resolver) { server, file -> Knowledge.upload(server, opened.name, file) }
    }
    val added = uploads.adding[opened.name]?.done
    LaunchedEffect(added) { if (added != 0 && documents.data != null) documents.reload() }
    Section(opened.title, onBack, button = {
        if (tab == 0 && opened.canEdit) {
            ActionButton(tr("Add files"), Icons.Outlined.UploadFile) { picker.launch(arrayOf("*/*")) }
        }
    }) {
        PrimaryTabRow(selectedTabIndex = tab) {
            listOf(tr("Documents") to Icons.Outlined.Description, tr("Web pages") to Icons.Outlined.Language, tr("Search") to Icons.Outlined.Search).forEachIndexed { index, (label, icon) ->
                Tab(tab == index, onClick = { tab = index }, text = { Text(label) }, icon = { Icon(icon, null) })
            }
        }
        when (tab) {
            0 -> {
                uploads.adding[opened.name]?.let { AddingFiles(it) { file -> uploads.dismiss(opened.name, file) } }
                Documents(http, opened, documents)
            }
            1 -> WebPages(http, opened)
            else -> TrySearch(http, opened)
        }
    }
}

/** How far the files being added are, and which ones weren't. They go on when the page is left. */
@Composable
fun AddingFiles(adding: Adding, onDismiss: (String) -> Unit) = Column {
    adding.now?.let { file ->
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(if (adding.total == 1) tr("Adding a file") else tr("Adding {} files", adding.total), style = MaterialTheme.typography.titleSmall)
            LinearProgressIndicator(progress = { adding.done.toFloat() / adding.total }, modifier = Modifier.fillMaxWidth())
            Hint(tr("{} of {} · {}", minOf(adding.done + 1, adding.total), adding.total, file))
        }
    }
    adding.failed.forEach { (file, why) -> ErrorBanner(tr("{} wasn't added: {}", file, why), action = tr("Dismiss")) { onDismiss(file) } }
}

/** The documents of a collection: filter them, read what the server stored, delete one. */
@Composable
private fun Documents(http: Http, opened: Opened, remote: Remote<List<String>>) {
    var filter by rememberSaveable { mutableStateOf("") }
    var reading by remember { mutableStateOf<String?>(null) }
    Status(remote)
    if (remote.data?.isEmpty() == true) {
        EmptyState(Icons.Outlined.Description, if (opened.canEdit) tr("No documents yet. Add files, or have web pages read in.") else tr("This collection has no documents yet."))
    }
    LazyColumn(contentPadding = ListPadding) {
        if (remote.data.orEmpty().size > 5) item { FilterField(filter, { filter = it }, tr("Find a document")) }
        items(remote.data.orEmpty().filter { it.contains(filter, ignoreCase = true) }) { entry ->
            Item(entry, Icons.Outlined.Description, onClick = { reading = entry }, trailing = {
                if (opened.canEdit) DeleteButton(entry) { remote.act { Knowledge.deleteEntry(http, opened.name, entry) } }
            })
        }
    }
    reading?.let { entry -> EntryDialog(http, opened.name, entry) { reading = null } }
}

/** The text the server keeps for one document, in a scrolling dialog. */
@Composable
private fun EntryDialog(http: Http, collection: String, entry: String, onDismiss: () -> Unit) {
    val remote = rememberRemote { Knowledge.content(http, collection, entry) }
    val content = remote.data ?: EntryContent("", 0)
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Outlined.Description, null) },
        title = { Text(entry, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Status(remote)
                if (remote.data != null) Hint(if (content.chunks == 1) tr("Stored as 1 passage.") else tr("Stored as {} passages.", content.chunks))
                SelectionContainer(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                    Text(content.text.ifBlank { if (remote.data != null) tr("No text was stored for this document.") else "" }, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(tr("Close")) } },
    )
}

/** Web pages the server reads into the collection and reads again on a schedule. */
@Composable
private fun WebPages(http: Http, opened: Opened) {
    val remote = rememberRemote { Knowledge.sources(http, opened.name) }
    var url by rememberSaveable { mutableStateOf("") }
    var hours by rememberSaveable { mutableStateOf("1") }
    Status(remote)
    LazyColumn(contentPadding = ListPadding) {
        if (opened.canEdit) {
            item {
                Card(
                    shape = MaterialTheme.shapes.extraLarge,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(tr("Add a web page"), style = MaterialTheme.typography.titleMedium)
                        Field(url, { url = it }, tr("Page address"), Icons.Outlined.Language)
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            OutlinedTextField(
                                hours, { hours = it.filter(Char::isDigit) },
                                label = { Text(tr("Read again every (hours)")) },
                                leadingIcon = { Icon(Icons.Outlined.Schedule, null) },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.weight(1f),
                            )
                            FilledTonalButton(
                                onClick = { remote.act { Knowledge.addSource(http, opened.name, url.trim(), (hours.toIntOrNull() ?: 1).coerceAtLeast(1) * 60); url = "" } },
                                enabled = url.isNotBlank() && !remote.busy,
                            ) { Text(tr("Add")) }
                        }
                    }
                }
            }
        }
        if (remote.data?.isEmpty() == true) item { Hint(tr("No web pages yet. The server reads a page in and keeps it up to date on its own.")) }
        items(remote.data.orEmpty(), key = { it.url }) { source ->
            val every = if (source.minutes % 60 == 0) tr("every {} h", source.minutes / 60) else tr("every {} min", source.minutes)
            val last = source.lastUpdate.take(16).replace('T', ' ').ifBlank { tr("not read yet") }
            Item(source.url, Icons.Outlined.Language, tr("Read {} · last: {}", every, last), trailing = {
                if (opened.canEdit) DeleteButton(source.url) { remote.act { Knowledge.removeSource(http, opened.name, source.url) } }
            })
        }
    }
}

/** Try the collection: what a chat would find for a question, with where each passage came from and how well it matched. */
@Composable
private fun TrySearch(http: Http, opened: Opened) {
    var query by rememberSaveable { mutableStateOf("") }
    var count by rememberSaveable { mutableIntStateOf(5) }
    var hits by remember { mutableStateOf<List<Passage>?>(null) }
    val remote = rememberRemote {}
    val search = { remote.act { hits = Knowledge.search(http, opened.name, query.trim(), count) } }
    Status(remote)
    LazyColumn(contentPadding = ListPadding, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            OutlinedTextField(
                query, { query = it },
                label = { Text(tr("Ask something")) },
                leadingIcon = { Icon(Icons.Outlined.TravelExplore, null) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { if (query.isNotBlank()) search() }),
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            )
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Hint(tr("Passages to find"))
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    listOf(3, 5, 10, 20).forEachIndexed { index, n ->
                        SegmentedButton(count == n, onClick = { count = n; if (query.isNotBlank() && hits != null) search() }, shape = SegmentedButtonDefaults.itemShape(index, 4)) { Text("$n") }
                    }
                }
            }
        }
        hits?.let { found -> if (found.isEmpty()) item { Hint(tr("Nothing matched. Try other words.")) } }
        itemsIndexed(hits.orEmpty()) { index, passage -> PassageCard(index + 1, passage) }
    }
}

@Composable
private fun PassageCard(number: Int, passage: Passage) = Card(
    shape = MaterialTheme.shapes.large,
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    modifier = Modifier.fillMaxWidth(),
) {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(listOf("$number", passage.source).filter(String::isNotBlank).joinToString(" · "), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        SelectionContainer { Text(passage.text, style = MaterialTheme.typography.bodyMedium) }
        passage.score?.let { score ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LinearProgressIndicator(progress = { score.toFloat().coerceIn(0f, 1f) }, modifier = Modifier.weight(1f))
                Text(tr("Match %.0f%%").format(score * 100), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** A quiet warning card. */
@Composable
private fun Notice(icon: ImageVector, text: String) = Card(
    shape = MaterialTheme.shapes.large,
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer, contentColor = MaterialTheme.colorScheme.onTertiaryContainer),
    modifier = Modifier.fillMaxWidth(),
) {
    Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(icon, null)
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}