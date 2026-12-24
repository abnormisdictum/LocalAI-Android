package app.localchat.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material.icons.outlined.SmartToy
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.localchat.AppViewModel
import app.localchat.core.Errors
import app.localchat.core.Http
import app.localchat.core.Page
import app.localchat.core.Place
import app.localchat.core.start
import app.localchat.core.text
import app.localchat.core.tr
import app.localchat.files.Files
import app.localchat.knowledge.Knowledge
import app.localchat.projects.chats
import app.localchat.ui.EmptyState
import app.localchat.ui.ErrorBanner
import app.localchat.ui.FilterField
import app.localchat.ui.Group
import app.localchat.ui.Hint
import app.localchat.ui.Item
import app.localchat.ui.ListPadding
import app.localchat.ui.LocalAccess
import app.localchat.ui.Plate
import app.localchat.ui.Section
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map

/** How long typing has to rest before the server is asked. */
const val REST_MS = 300L

/** Where to look: in chats of one origin, or in [FILES] or [KNOWLEDGE]. */
enum class Scope(private val words: String, val origin: String = "") {
    ALL("All chats"), MINE("My chats", ChatSearch.MINE), AUTOMATED("Automated", ChatSearch.AUTOMATED), FILES("Files"), KNOWLEDGE("Knowledge");

    val label get() = tr(words)
}

/** What a search found, and what to know about it. Only one of the lists has anything in it. */
private class Finds(val chats: List<ChatHit> = emptyList(), val others: List<Other> = emptyList(), val note: String = "")

/** A file or a passage that was found, and the page it is on. */
private class Other(val title: String, val icon: ImageVector, val detail: String, val page: Page)

private suspend fun find(http: Http, words: String, scope: Scope): Finds = when (scope) {
    Scope.FILES -> Files.search(http, words, Files.HOME).let { found ->
        Finds(
            others = found.hits.map { Other(Files.name(it.path), if (it.folder) Icons.Outlined.Folder else fileIcon(Files.mime(it.path)), it.snippet.ifEmpty { Files.name(Files.parent(it.path)) }, if (it.folder) Page(Place.FILES, it.path, Files.name(it.path)) else Page(Place.FILE, it.path)) },
            note = if (found.reading > 0) tr("The server is still reading {} documents, so some may be missing.", found.reading) else "",
        )
    }
    Scope.KNOWLEDGE -> coroutineScope {
        val passages = Knowledge.collections(http).map { name -> async { Knowledge.search(http, name, words).map { name to it } } }.awaitAll().flatten()
        Finds(others = passages.sortedByDescending { (_, it) -> it.score ?: 0.0 }.map { (name, it) -> Other(it.source.ifBlank { name }, Icons.AutoMirrored.Outlined.MenuBook, it.text.trim(), Page(Place.COLLECTION, name)) })
    }
    else -> ChatSearch.find(http, words, scope.origin).let { Finds(it.hits, note = if (it.incomplete) tr("The server is still reading older chats, so some may be missing.") else "") }
}

/**
 * Searches the words of every chat on the server, the person's files or their knowledge; a tapped
 * chat opens at that message, anything else its page. [start] names the words to begin with, and the [Scope].
 */
@Composable
fun SearchScreen(vm: AppViewModel, start: Page, go: (Page) -> Unit, onBack: () -> Unit, onOpen: (ChatHit) -> Unit) {
    var words by rememberSaveable { mutableStateOf(start.name) }
    var scope by rememberSaveable { mutableStateOf(Scope.entries.find { it.name == start.names.getOrNull(1) } ?: Scope.ALL) }
    var found by remember { mutableStateOf<Finds?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val field = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (words.isEmpty()) field.requestFocus() }
    LaunchedEffect(words, scope) {
        error = null
        if (words.isBlank()) { found = null; busy = false; return@LaunchedEffect }
        busy = true
        delay(REST_MS)
        try {
            found = find(vm.session.http, words.trim(), scope)
        } catch (left: CancellationException) {
            throw left
        } catch (failure: Exception) {
            found = null
            error = Errors.describe(failure, vm.session.devMode)
        }
        busy = false
    }
    val access = LocalAccess.current
    Section(tr("Search"), onBack = onBack) {
        FilterField(words, { words = it }, tr("Search every chat"), Modifier.padding(horizontal = 16.dp).focusRequester(field))
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Scope.entries.filter { it != Scope.KNOWLEDGE || access.can("collections") }.forEach { each ->
                FilterChip(selected = scope == each, onClick = { scope = each; found = null }, label = { Text(each.label) })
            }
        }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        error?.let { ErrorBanner(it) }
        val finds = found
        when {
            words.isBlank() -> EmptyState(Icons.Outlined.Search, tr("Find anything you or the model wrote, in any chat, or look in your files and knowledge."))
            finds == null -> Unit
            finds.chats.isEmpty() && finds.others.isEmpty() -> if (!busy) EmptyState(Icons.Outlined.SearchOff, tr("Nothing found. {}", finds.note).trim())
            else -> LazyColumn(contentPadding = ListPadding, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(finds.chats, key = { it.chat.id }) { hit -> Hit(hit) { onOpen(hit) } }
                item { Group(finds.others) { Item(it.title, it.icon, it.detail, onClick = { go(it.page) }) } }
                if (finds.note.isNotEmpty()) item { Hint(finds.note) }
            }
        }
    }
}

/** A chat that matches: its name, who wrote the line and when, and the line with the found words marked. */
@Composable
private fun Hit(hit: ChatHit, onClick: () -> Unit) = Plate(Modifier.fillMaxWidth(), onClick = onClick) {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(if (hit.chat.automated) Icons.Outlined.Bolt else if (hit.chat.agentId.isNotEmpty()) Icons.Outlined.SmartToy else Icons.AutoMirrored.Outlined.Chat, null, tint = MaterialTheme.colorScheme.primary)
            Column(Modifier.weight(1f)) {
                Text(hit.chat.title.ifBlank { tr("Untitled chat") }, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    listOfNotNull(
                        period(hit.at.ifBlank { hit.chat.updated }, LocalDate.now()),
                        if (hit.seq == 0L) tr("in the title") else if (hit.mine) tr("your message") else tr("a reply"),
                        tr("{} matches", hit.matches).takeIf { hit.matches > 1 },
                    ).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (hit.snippet.isNotBlank()) {
            Text(
                marked(hit),
                style = MaterialTheme.typography.bodyMedium, maxLines = 4, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** The line that was found, with the found words marked. */
@Composable
fun marked(hit: ChatHit): AnnotatedString {
    val mark = SpanStyle(background = MaterialTheme.colorScheme.primaryContainer, color = MaterialTheme.colorScheme.onPrimaryContainer, fontWeight = FontWeight.Medium)
    return buildAnnotatedString { append(hit.snippet); hit.marks.forEach { addStyle(mark, it.first, it.last + 1) } }
}
