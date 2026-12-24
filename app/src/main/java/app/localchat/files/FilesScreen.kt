package app.localchat.files

import android.text.format.Formatter
import android.view.View
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.DriveFileMove
import androidx.compose.material.icons.automirrored.outlined.InsertDriveFile
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.DriveFileRenameOutline
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderShared
import androidx.compose.material.icons.outlined.FolderSpecial
import androidx.compose.material.icons.outlined.FolderZip
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.SaveAlt
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Unarchive
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import app.localchat.automations.moment
import app.localchat.chat.PendingFile
import app.localchat.chat.fileIcon
import app.localchat.chat.pending
import app.localchat.core.Http
import app.localchat.core.start
import app.localchat.core.text
import app.localchat.core.tr
import app.localchat.core.webPage
import app.localchat.knowledge.AddingFiles
import app.localchat.projects.UndoBar
import app.localchat.projects.ago
import app.localchat.projects.chats
import app.localchat.ui.ActionButton
import app.localchat.ui.Confirm
import app.localchat.ui.EmptyState
import app.localchat.ui.FilterField
import app.localchat.ui.Hint
import app.localchat.ui.Item
import app.localchat.ui.ListHeader
import app.localchat.ui.ListPadding
import app.localchat.ui.Remote
import app.localchat.ui.Section
import app.localchat.ui.Status
import app.localchat.ui.group
import app.localchat.ui.rememberRemote
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNot
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** What the files page shows at its top level. */
private enum class FileTab(private val words: String) {
    ALL("All"), SHARED("Shared with me"), TRASH("Trash"), HISTORY("History");

    val label get() = tr(words)
}

/**
 * The person's files on the server: their folders, what others share with them, the Trash and what
 * was changed. Back goes up one folder. [onAsk] starts a chat about a file. Given another [start], it shows only that folder, called [title].
 */
@Composable
fun FilesScreen(http: Http, uploads: Uploads, onAsk: (String) -> Unit, onBack: () -> Unit, start: String = Files.HOME, title: String = tr("Files")) {
    var tab by rememberSaveable { mutableStateOf(FileTab.ALL) }
    var folder by rememberSaveable { mutableStateOf(start) }
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    var words by rememberSaveable { mutableStateOf("") }
    val listing = key(folder) { rememberRemote { Files.list(http, folder) } }
    val place = key(folder) { rememberLazyListState() }
    val undoing = remember(listing) { Undoing(http, listing) }
    val takeout = rememberTakeout(http)
    var changed by remember { mutableIntStateOf(0) }
    LaunchedEffect(http) { Files.changes(http).drop(1).collect { changed++ } } // the first only says it is connected
    LaunchedEffect(changed, uploads.adding[folder]?.done) { if (listing.data != null) listing.reload() }
    open?.let { path ->
        FileScreen(http, path, onAsk, onBack = { open = null })
        return
    }
    val home = folder == start
    val go = { path: String -> folder = path; words = "" }
    Section(
        if (home) title else Files.name(folder),
        onBack = { if (words.isNotEmpty()) words = "" else if (home) onBack() else go(Files.parent(folder)) },
        remote = listing.takeIf { tab == FileTab.ALL },
        button = { if (tab == FileTab.ALL && listing.data != null) AddButton(http, folder, listing, uploads) },
    ) {
        TakeoutStatus(takeout)
        if (folder == Files.HOME) {
            var trashed by remember { mutableStateOf<Int?>(null) }
            LaunchedEffect(changed, listing.data) { trashed = runCatching { Files.trashCount(http) }.getOrNull() }
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FileTab.entries.forEach { each ->
                    FilterChip(tab == each, onClick = { tab = each }, label = { Text(each.label + trashed?.takeIf { each == FileTab.TRASH && it > 0 }?.let { " $it" }.orEmpty()) })
                }
            }
        }
        when (tab) {
            FileTab.ALL -> {
                uploads.adding[folder]?.let { AddingFiles(it) { file -> uploads.dismiss(folder, file) } }
                undoing.Bar()
                FilterField(words, { words = it }, if (folder == Files.HOME) tr("Search your files") else tr("Search in {}", Files.name(folder)), Modifier.padding(horizontal = 16.dp))
                if (words.trim().length > 1) Found(http, words.trim(), folder, onFolder = go, onFile = { open = it })
                else Folder(http, folder, listing, place, undoing, takeout, onFolder = go, onFile = { open = it })
            }
            FileTab.SHARED -> SharedFolders(http)
            FileTab.TRASH -> Trash(http, changed, onRestored = { listing.reload() })
            FileTab.HISTORY -> History(http, Files.HOME, changed)
        }
    }
}

/** Takes changes back: offers it after one was made, and asks when later changes are in the way. */
class Undoing(private val http: Http, private val remote: Remote<*>) {
    private var offer by mutableStateOf<Pair<String, Long>?>(null)
    private var stopped by mutableStateOf<Pair<Long, List<String>>?>(null)

    /** Offers to undo [rev], which did what [text] says; without one there is nothing to offer. */
    fun offer(text: String, rev: Long?) {
        offer = rev?.takeIf { it > 0 }?.let { text to it }
    }

    fun undo(rev: Long, skip: Boolean = false) = remote.act {
        val clashes = Files.undo(http, rev, skip).clashes
        if (offer?.second == rev) offer = null
        stopped = if (clashes.isEmpty() || skip) null else rev to clashes
    }

    @Composable
    fun Bar() {
        offer?.let { (text, rev) ->
            UndoBar(text) { undo(rev) }
            LaunchedEffect(rev) { delay(OFFER_MS); if (offer?.second == rev) offer = null }
        }
        stopped?.let { (rev, clashes) ->
            Confirm(
                tr("Changed since then"), tr("Changed later: {}. So this can't be undone as a whole. You can leave that and undo the rest.", names(clashes)),
                tr("Undo the rest"), onConfirm = { stopped = null; undo(rev, skip = true) }, onDismiss = { stopped = null },
            )
        }
    }

    private companion object {
        const val OFFER_MS = 10_000L
    }
}

/** "a.txt", "a.txt and b.txt", "a.txt and 4 more". */
private fun names(paths: List<String>) = when (paths.size) {
    0 -> ""
    1 -> Files.name(paths[0])
    2 -> tr("{} and {}", Files.name(paths[0]), Files.name(paths[1]))
    else -> tr("{} and {} more", Files.name(paths[0]), paths.size - 1)
}

private fun icon(entry: Entry) = when {
    entry.folder && entry.managed.isNotEmpty() -> Icons.Outlined.FolderSpecial
    entry.folder -> Icons.Outlined.Folder
    else -> icon(entry.path)
}

private fun icon(path: String): ImageVector = when {
    Files.isArchive(path) -> Icons.Outlined.FolderZip
    Files.look(path) == Look.NONE -> Icons.AutoMirrored.Outlined.InsertDriveFile
    else -> fileIcon(Files.mime(path))
}

/** What [folder] holds: the person's own, then what LocalAI made. */
@Composable
private fun Folder(http: Http, folder: String, listing: Remote<Listing>, place: LazyListState, undoing: Undoing, takeout: Takeout, onFolder: (String) -> Unit, onFile: (String) -> Unit) {
    val here = listing.data ?: return
    if (here.entries.isEmpty()) return EmptyState(Icons.Outlined.Folder, if (folder == Files.HOME) tr("Nothing here yet. Files you add, and those your chats make for you, are kept here on your server.") else tr("This folder is empty."))
    val context = LocalContext.current
    var chosen by rememberSaveable { mutableStateOf(emptyList<String>()) }
    val several = here.own.filter { it.path in chosen }
    if (several.isNotEmpty()) Several(http, several, listing, undoing, onDone = { chosen = emptyList() })
    val row: @Composable (Entry) -> Unit = { entry ->
        // What LocalAI reads or made is changed one by one, with its warning.
        val choose = { chosen = if (entry.path in chosen) chosen - entry.path else chosen + entry.path }.takeIf { entry.managed.isEmpty() && Files.loss(entry) == null }
        val detail = listOfNotNull(
            tr("Another version of {}", Files.name(entry.conflict)).takeIf { entry.conflict.isNotEmpty() },
            Formatter.formatShortFileSize(context, entry.size).takeUnless { entry.folder },
            ago(entry.modified).takeIf(String::isNotEmpty),
        ).joinToString(" · ")
        Item(entry.name, icon(entry), if (entry.folder && entry.managed.isNotEmpty()) about(entry.managed) else detail, onClick = { if (several.isNotEmpty()) choose?.invoke() else if (entry.folder) onFolder(entry.path) else onFile(entry.path) }, onHold = choose, picked = entry.path in chosen) {
            if (several.isEmpty()) EntryMenu(http, entry, listing, undoing, takeout)
        }
    }
    LazyColumn(state = place, contentPadding = ListPadding) {
        group(here.own, key = { it.path }) { row(it) }
        if (here.managed.isNotEmpty()) item { ListHeader(tr("Managed by LocalAI")) }
        group(here.managed, key = { it.path }) { row(it) }
    }
}

/** What can be done with [entries] together: moving them, or putting them in the Trash. */
@Composable
private fun Several(http: Http, entries: List<Entry>, listing: Remote<Listing>, undoing: Undoing, onDone: () -> Unit) {
    var moving by rememberSaveable { mutableStateOf(false) }
    val from = Files.parent(entries.first().path)
    BackHandler(onBack = onDone)
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(tr("{} chosen", entries.size), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
        IconButton(onClick = { moving = true }) { Icon(Icons.AutoMirrored.Outlined.DriveFileMove, tr("Move them")) }
        IconButton(onClick = { onDone(); listing.act { entries.forEach { Files.delete(http, it.path) }; undoing.offer("", null) } }) { Icon(Icons.Outlined.Delete, tr("Move them to the Trash")) }
        IconButton(onClick = onDone) { Icon(Icons.Outlined.Close, tr("Choose none")) }
    }
    if (moving) PickFolder(
        http, from, title = { tr("Move {} to {}", entries.size, Files.name(it)) }, action = tr("Move here"), onDismiss = { moving = false },
        problem = { at, there ->
            val inside = entries.any { at == it.path || at.startsWith(it.path + "/") }
            val taken = entries.filter { there.has(it.name) }.map(Entry::path)
            if (at == from) "" else if (inside) tr("A folder can't go into itself.") else if (taken.isNotEmpty()) tr("Already in this folder: {}.", names(taken)) else null
        },
    ) { to -> moving = false; onDone(); listing.act { entries.forEach { Files.move(http, it.path, Files.inside(to, it.name)) }; undoing.offer("", null) } }
}

private fun about(managed: String) = when (managed) {
    "localai" -> tr("Settings LocalAI reads, such as your profile and theme.")
    "chats" -> tr("One folder per chat, with its files.")
    "projects" -> tr("One folder per project.")
    "memory" -> tr("The notes the assistant keeps about you.")
    "pages" -> tr("The pages in your workspace.")
    "skills" -> tr("The skills your agents use.")
    else -> tr("Made and used by LocalAI.")
}

/** What can be done with one file or folder. */
@Composable
private fun EntryMenu(http: Http, entry: Entry, listing: Remote<Listing>, undoing: Undoing, takeout: Takeout) {
    var menu by remember { mutableStateOf(false) }
    var asking by rememberSaveable { mutableStateOf("") }
    val here = listing.data ?: return
    val loss = Files.loss(entry)
    val delete: () -> Unit = { listing.act { undoing.offer(tr("Moved “{}” to the Trash.", entry.name), Files.delete(http, entry.path)) } }
    val move: (String, String) -> Unit = { to, text -> listing.act { undoing.offer(text, Files.move(http, entry.path, to)) } }
    @Composable fun choice(label: String, icon: ImageVector, onClick: () -> Unit) =
        DropdownMenuItem(text = { Text(label) }, leadingIcon = { Icon(icon, null) }, onClick = { menu = false; onClick() })
    Box {
        IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, tr("More for {}", entry.name)) }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            if (!entry.folder) {
                choice(tr("Save to this phone"), Icons.Outlined.SaveAlt) { takeout.save(Files.parcel(entry.path)) }
                choice(tr("Share to an app"), Icons.Outlined.Share) { takeout.share(Files.parcel(entry.path)) }
                if (Files.isArchive(entry.path)) choice(tr("Unpack here"), Icons.Outlined.Unarchive) { listing.act { Files.unpack(http, entry.path) } }
            }
            choice(tr("Rename"), Icons.Outlined.DriveFileRenameOutline) { asking = "rename" }
            if (loss == null) choice(tr("Move"), Icons.AutoMirrored.Outlined.DriveFileMove) { asking = "move" }
            choice(tr("Move to Trash"), Icons.Outlined.Delete) { if (loss == null) delete() else asking = "delete" }
        }
    }
    when (asking) {
        "rename" -> AskName(tr("Rename {}", entry.name), entry.name, here, tr("Rename"), loss?.let { tr("{} LocalAI reads it only under this name.", it) }, onDismiss = { asking = "" }) { name ->
            asking = ""
            move(Files.inside(Files.parent(entry.path), name), tr("Renamed to “{}”.", name))
        }
        "move" -> MoveTo(http, entry, onDismiss = { asking = "" }) { to ->
            asking = ""
            move(Files.inside(to, entry.name), tr("Moved to {}.", Files.name(to)))
        }
        "delete" -> Confirm(tr("Move {} to the Trash?", entry.name), tr("{} You can bring it back from the Trash.", loss), tr("Move to Trash"), onConfirm = { asking = ""; delete() }, onDismiss = { asking = "" })
    }
}

/** Asks for the name of a file or folder in [here], saying why one can't be used; [warning] is what else to know. */
@Composable
private fun AskName(title: String, before: String, here: Listing, action: String, warning: String? = null, onDismiss: () -> Unit, onDone: (String) -> Unit) {
    var name by rememberSaveable { mutableStateOf(before) }
    val wanted = name.trim()
    // Its own name in other capitals isn't taken.
    val problem = Files.problem(wanted, here.copy(entries = here.entries.filterNot { it.name == before }))
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text(tr("Name")) }, singleLine = true, isError = problem != null && name.isNotEmpty(), supportingText = problem?.takeIf { name.isNotEmpty() }?.let { { Text(it) } })
                warning?.let { Text(it) }
            }
        },
        confirmButton = { TextButton(onClick = { onDone(wanted) }, enabled = problem == null && wanted != before) { Text(action) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Cancel")) } },
    )
}

/** Asks for the folder [entry] should go to, walking from the one it is in. */
@Composable
private fun MoveTo(http: Http, entry: Entry, onDismiss: () -> Unit, onPick: (String) -> Unit) {
    val from = Files.parent(entry.path)
    PickFolder(
        http, from, title = { tr("Move {} to {}", entry.name, Files.name(it)) }, action = tr("Move here"), onDismiss = onDismiss, without = entry.path,
        problem = { at, here -> if (at == from) "" else if (here.has(entry.name)) tr("“{}” is already in this folder.", entry.name) else null }, onPick = onPick,
    )
}

/** Asks for a folder, walking from [start]; [without] isn't offered. One with a [problem] can't be picked, which its words (if any) explain. */
@Composable
fun PickFolder(http: Http, start: String, title: (String) -> String, action: String, onDismiss: () -> Unit, without: String = "", problem: (String, Listing) -> String? = { _, _ -> null }, onPick: (String) -> Unit) =
    Walk(http, start, title, onDismiss, offered = { it.folder && it.path != without }, onFile = {}) { at, listing ->
        val wrong = listing?.let { problem(at, it) }
        if (!wrong.isNullOrEmpty()) Hint(wrong)
        TextButton(onClick = { onPick(at) }, enabled = listing != null && wrong == null) { Text(action) }
    }

/** Asks for one of the person's files that the app shows as one of [looks]. */
@Composable
fun PickFile(http: Http, vararg looks: Look, onDismiss: () -> Unit, onPick: (String) -> Unit) =
    Walk(http, Files.HOME, Files::name, onDismiss, offered = { it.folder || Files.look(it.path) in looks }, onFile = onPick) { _, _ -> }

/** A dialog that walks through the person's folders from [start], showing what is [offered]; [end] is told where it is and what is there. */
@Composable
private fun Walk(http: Http, start: String, title: (String) -> String, onDismiss: () -> Unit, offered: (Entry) -> Boolean, onFile: (String) -> Unit, end: @Composable (String, Listing?) -> Unit) {
    var at by rememberSaveable { mutableStateOf(start) }
    val listing = key(at) { rememberRemote { Files.list(http, at) } }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title(at)) },
        text = {
            Column {
                Status(listing)
                LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    if (at != Files.HOME) item { Item(tr("Up to {}", Files.name(Files.parent(at))), Icons.Outlined.ArrowUpward, onClick = { at = Files.parent(at) }) }
                    group(listing.data?.let { it.own + it.managed }.orEmpty().filter(offered), key = { it.path }) { entry -> Item(entry.name, icon(entry), onClick = { if (entry.folder) at = entry.path else onFile(entry.path) }) }
                }
            }
        },
        confirmButton = { end(at, listing.data) },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Cancel")) } },
    )
}

/** Adds to [folder]: files of this phone, or a new folder. When a name is taken it asks what to do. */
@Composable
private fun AddButton(http: Http, folder: String, listing: Remote<Listing>, uploads: Uploads) {
    val resolver = LocalContext.current.contentResolver
    var menu by remember { mutableStateOf(false) }
    var naming by rememberSaveable { mutableStateOf(false) }
    var taken by remember { mutableStateOf(emptyList<PendingFile>()) }
    val here = listing.data ?: return
    val add = { files: List<PendingFile>, replace: Boolean ->
        uploads.add(folder, files, resolver) { server, file -> Files.upload(server, folder, file, here.limit, replace) }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        val (clash, free) = uris.map(resolver::pending).partition { here.has(it.name) }
        add(free, false)
        taken = clash
    }
    Box {
        ActionButton(tr("Add"), Icons.Outlined.Add) { menu = true }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(text = { Text(tr("Files from this phone")) }, leadingIcon = { Icon(Icons.Outlined.UploadFile, null) }, onClick = { menu = false; picker.launch(arrayOf("*/*")) })
            DropdownMenuItem(text = { Text(tr("New folder")) }, leadingIcon = { Icon(Icons.Outlined.CreateNewFolder, null) }, onClick = { menu = false; naming = true })
        }
    }
    if (naming) AskName(tr("New folder"), "", here, tr("Create"), onDismiss = { naming = false }) { name ->
        naming = false
        listing.act { Files.makeFolder(http, Files.inside(folder, name)) }
    }
    if (taken.isNotEmpty()) {
        val settle = { replace: Boolean? -> replace?.let { add(taken, it) }; taken = emptyList() }
        AlertDialog(
            onDismissRequest = { settle(null) },
            title = { Text(if (taken.size == 1) tr("This name is taken") else tr("These names are taken")) },
            text = { Text(tr("Already in {}: {}. Keep both gives the new one another name. A replaced file can be brought back from History.", Files.name(folder), names(taken.map(PendingFile::name)))) },
            confirmButton = {
                TextButton(onClick = { settle(true) }) { Text(tr("Replace")) }
                TextButton(onClick = { settle(false) }) { Text(tr("Keep both")) }
            },
            dismissButton = { TextButton(onClick = { settle(null) }) { Text(tr("Skip")) } },
        )
    }
}

/** Files under [folder] whose name or text has [words]. */
@Composable
private fun Found(http: Http, words: String, folder: String, onFolder: (String) -> Unit, onFile: (String) -> Unit) {
    var found by remember { mutableStateOf<FileHits?>(null) }
    val remote = key(words) {
        rememberRemote { delay(TYPING_MS); Files.search(http, words, folder).also { found = it } } // once the person stops typing
    }
    Status(remote)
    val hits = found ?: return
    LazyColumn(contentPadding = ListPadding) {
        if (hits.hits.isEmpty() && !remote.busy) item { Hint(tr("Nothing found for “{}”.", words)) }
        group(hits.hits) { hit ->
            Item(Files.name(hit.path), if (hit.folder) Icons.Outlined.Folder else icon(hit.path), listOf(Files.name(Files.parent(hit.path)), hit.place, hit.snippet).filter(String::isNotEmpty).joinToString(" · "), onClick = { if (hit.folder) onFolder(hit.path) else onFile(hit.path) })
        }
        if (hits.reading > 0) item { Hint(tr("Your server is still reading {} documents. Search again in a moment to find more.", hits.reading)) }
        if (hits.more) item { Hint(tr("There is more. Add a word to narrow it down.")) }
    }
}

private const val TYPING_MS = 350L

/** The folders others share with the person, which only their chats can look into. */
@Composable
private fun SharedFolders(http: Http) {
    val remote = rememberRemote { Files.shared(http) }
    val browser = LocalUriHandler.current
    Status(remote)
    val folders = remote.data ?: return
    LazyColumn(contentPadding = ListPadding) {
        item { Hint(if (folders.isEmpty()) tr("Nobody shares a folder with you.") else tr("Your chats can use the files in these folders. LocalAI doesn't let apps look inside them.")) }
        group(folders, key = { it.id }) { folder ->
            Item(folder.name, Icons.Outlined.FolderShared, listOfNotNull(folder.owner.takeIf(String::isNotEmpty)?.let { tr("From {}", it) }, if (folder.canWrite) tr("Can edit") else tr("View only")).joinToString(" · "))
        }
        item { TextButton(onClick = { http.webPage("/app/files")?.let(browser::openUri) }) { Text(tr("Share a folder on LocalAI's web page")) } }
    }
}

/** What is about to be deleted for good: one thing, or the whole Trash without a [rev]. */
private data class Doomed(val rev: Long?, val name: String, val weight: Weight)

/** What was deleted: bring it back, or delete it for good. */
@Composable
private fun Trash(http: Http, changed: Int, onRestored: () -> Unit) {
    var pages by rememberSaveable { mutableIntStateOf(1) }
    val remote = rememberRemote {
        var all = Files.trash(http)
        repeat(pages - 1) { all.next?.let { next -> all = Files.trash(http, next).let { TrashPage(all.items + it.items, it.next) } } }
        all
    }
    val undoing = remember { Undoing(http, remote) }
    var doomed by remember { mutableStateOf<Doomed?>(null) }
    LaunchedEffect(changed, pages) { if (remote.data != null) remote.reload() }
    Status(remote)
    undoing.Bar()
    val trash = remote.data ?: return
    if (trash.items.isEmpty()) return EmptyState(Icons.Outlined.Delete, tr("The Trash is empty."))
    LazyColumn(contentPadding = ListPadding) {
        item { TextButton(onClick = { remote.act { doomed = Doomed(null, "", Files.weigh(http, null)) } }) { Text(tr("Empty the Trash")) } }
        group(trash.items, key = { it.rev }) { item ->
            Item(names(item.paths).ifEmpty { item.title }, item.paths.firstOrNull()?.let(::icon) ?: Icons.Outlined.Delete, origin(item)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { undoing.undo(item.rev).invokeOnCompletion { onRestored() } }) { Text(tr("Restore")) }
                    IconButton(onClick = { remote.act { doomed = Doomed(item.rev, names(item.paths), Files.weigh(http, item.rev)) } }) { Icon(Icons.Outlined.DeleteForever, tr("Delete {} for good", names(item.paths))) }
                }
            }
        }
        if (trash.next != null) item { TextButton(onClick = { pages++ }, Modifier.fillMaxWidth()) { Text(tr("Show more")) } }
    }
    doomed?.let { (rev, name, weight) ->
        val size = Formatter.formatShortFileSize(LocalContext.current, weight.bytes)
        Confirm(
            if (rev == null) tr("Empty the Trash?") else tr("Delete {} for good?", name),
            tr("Files: {}, folders: {}, together {}. They go with their earlier versions, and that can't be undone.", weight.files, weight.folders, size),
            if (rev == null) tr("Empty") else tr("Delete"), onConfirm = { doomed = null; remote.act { Files.purge(http, rev) } }, onDismiss = { doomed = null },
        )
    }
}

private fun origin(item: Trashed) = listOfNotNull(item.paths.firstOrNull()?.let { tr("From {}", Files.name(Files.parent(it))) }, ago(item.at).takeIf(String::isNotEmpty)).joinToString(" · ")

/** What was changed in the folder or file [path], newest first, each to be undone. */
@Composable
fun History(http: Http, path: String, changed: Int = 0, onUndone: () -> Unit = {}) {
    val remote = rememberRemote { Files.history(http, path) }
    val undoing = remember { Undoing(http, remote) }
    LaunchedEffect(changed) { if (remote.data != null) remote.reload() }
    Status(remote)
    undoing.Bar()
    val changes = remote.data ?: return
    if (changes.isEmpty()) return EmptyState(Icons.Outlined.History, tr("No changes yet."))
    LazyColumn(contentPadding = ListPadding) {
        group(changes, key = { it.rev }) { change ->
            Item(what(change), Icons.Outlined.History, listOf(who(change.kind), ago(change.at)).filter(String::isNotEmpty).joinToString(" · ")) {
                if (change.kind != "undo") TextButton(onClick = { undoing.undo(change.rev).invokeOnCompletion { onUndone() } }) { Text(tr("Undo")) }
            }
        }
    }
}

/** A change in words, such as "Renamed plan.md to trip.md" or "Changed budget.xlsx and 2 more". */
internal fun what(change: Change): String {
    val first = change.ops.firstOrNull() ?: return change.title.ifEmpty { tr("Changed something") }
    val paths = names(change.ops.map { it.path })
    return when {
        change.kind == "undo" -> tr("Undid a change to {}", paths)
        change.ops.any { it.kind != first.kind } -> tr("Changed {}", paths)
        first.kind == "create" -> tr("Added {}", paths)
        first.kind == "delete" -> tr("Deleted {}", paths)
        first.kind != "move" -> tr("Changed {}", paths)
        change.ops.size == 1 && Files.parent(first.from) == Files.parent(first.path) -> tr("Renamed {} to {}", Files.name(first.from), paths)
        else -> tr("Moved {}", paths)
    }
}

private fun who(kind: String) = when (kind) {
    "agent" -> tr("By a chat")
    "upload" -> tr("Uploaded")
    else -> tr("By you")
}
