package app.localchat.projects

import android.content.Context
import android.text.format.DateUtils
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Notes
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Badge
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.ReportProblem
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.localchat.AppViewModel
import app.localchat.core.Http
import app.localchat.core.Page
import app.localchat.core.Place
import app.localchat.core.tr
import app.localchat.files.what
import app.localchat.talk.TalkStore
import app.localchat.ui.ActionButton
import app.localchat.ui.EmptyState
import app.localchat.ui.Field
import app.localchat.ui.FilterField
import app.localchat.ui.Hint
import app.localchat.ui.Item
import app.localchat.ui.ListHeader
import app.localchat.ui.ListPadding
import app.localchat.ui.Section
import app.localchat.ui.rememberRemote
import java.time.OffsetDateTime

/** The longest project name the server takes. */
private const val NAME_MAX = 120

/** The filters over the list, with the status each one shows (null: all). */
private val filters get() = listOf(tr("All") to null, tr("Active") to Project.ACTIVE, tr("Archived") to Project.ARCHIVED, tr("Broken") to Project.BROKEN)

/**
 * The person's projects (mockup B): a search, filters by status with counts, one card per project and
 * a New button. A deleted project
 * leaves at once and an Undo bar stays while its delete waits.
 */
@Composable
fun ProjectsScreen(vm: AppViewModel, go: (Page) -> Unit, onBack: () -> Unit) {
    val list = vm.projects
    val talk = talkProject(LocalContext.current, vm.session.http)
    val remote = rememberRemote { list.load() }
    var creating by rememberSaveable { mutableStateOf(false) }
    if (creating) return ProjectEditor(vm, null, onDone = { saved -> creating = false; saved?.let { go(Page(Place.PROJECT, it.id)) } }, onBack = { creating = false })
    var query by rememberSaveable { mutableStateOf("") }
    var status by rememberSaveable { mutableStateOf<String?>(null) }
    val all = list.shown
    val shown = all.filter { (status == null || it.status == status) && (it.name + " " + it.description).contains(query.trim(), ignoreCase = true) }
    Section(tr("Projects"), onBack = onBack, remote = remote, button = {
        if (!list.off) ActionButton(tr("New project"), Icons.Outlined.Add) { creating = true }
    }) {
        Box(Modifier.fillMaxSize()) {
            when {
                list.off -> EmptyState(Icons.Outlined.Layers, tr("Projects are not available on this server."))
                remote.data != null && all.isEmpty() && list.shared.isEmpty() -> EmptyState(Icons.Outlined.Layers, tr("A project keeps the files, memory, tool choices and chats of one stream together. Start one with New project, then put chats in it."))
                else -> LazyColumn(contentPadding = ListPadding) {
                    item { Hint(tr("A project keeps the files, memory, tool choices and chats of one stream together.")) }
                    item { FilterField(query, { query = it }, tr("Search projects")) }
                    item {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            filters.forEach { (label, value) ->
                                val count = all.count { value == null || it.status == value }
                                if (value == null || count > 0) FilterChip(selected = status == value, onClick = { status = value }, label = { Text("$label $count") })
                            }
                        }
                    }
                    if (shown.isEmpty() && all.isNotEmpty()) item { Hint(tr("No projects match. Clear the search or the filter.")) }
                    items(shown, key = { it.id }) { project -> ProjectCard(project, usedByTalk = project.id == talk) { go(Page(Place.PROJECT, project.id)) } }
                    if (list.shared.isNotEmpty()) item { ListHeader(tr("Shared with you")) }
                    items(list.shared, key = { it.id }) { project ->
                        val state = if (project.active) "" else if (project.archived) tr("Archived by its owner") else tr("It needs repair by its owner")
                        Item(project.name, Icons.Outlined.Layers, listOf(state, tr("From {}", project.owner), project.description).filter(String::isNotBlank).joinToString(" · "), onClick = { go(Page(Place.SHARED_PROJECT, project.id)) }.takeIf { project.active })
                    }
                }
            }
            Column(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 88.dp)) {
                list.deleting.keys.forEach { project -> UndoBar(tr("Deleted “{}”.", project.name)) { list.undo(project) } }
            }
        }
    }
}

/** One project: its tile, name, description, chat count and last change; archived ones are quieter, broken ones say why. */
@Composable
private fun ProjectCard(project: Project, usedByTalk: Boolean, onOpen: () -> Unit) = Item(
    project.name,
    when {
        project.broken -> Icons.Outlined.ReportProblem
        project.archived -> Icons.Outlined.Inventory2
        else -> Icons.Outlined.Layers
    },
    listOfNotNull(
        project.error.takeIf { project.broken } ?: project.description.takeIf(String::isNotBlank),
        listOfNotNull(
            tr("Archived").takeIf { project.archived },
            tr("Used by Talk").takeIf { usedByTalk },
            chats(project.chatCount),
            ago(project.updated).takeIf(String::isNotEmpty),
        ).joinToString(" · "),
    ).joinToString("\n"),
    onClick = onOpen,
)

/** "1 chat", "6 chats". */
fun chats(count: Int) = if (count == 1) tr("1 chat") else tr("{} chats", count)

/** A short bar with a message and Undo, as Android's snackbar looks. */
@Composable
fun UndoBar(text: String, onUndo: () -> Unit) = Surface(
    color = MaterialTheme.colorScheme.inverseSurface,
    contentColor = MaterialTheme.colorScheme.inverseOnSurface,
    shape = MaterialTheme.shapes.small,
    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
) {
    Row(Modifier.padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        TextButton(onClick = onUndo) { Text(tr("Undo"), color = MaterialTheme.colorScheme.inversePrimary) }
    }
}

/**
 * A new project, or the changes to [original] (mockup G): name, description, then the attached tools
 * and the limit. Save sends them; a refusal shows above the form with it still open. [onDone] gets the
 * saved project.
 */
@Composable
fun ProjectEditor(vm: AppViewModel, original: Project?, onDone: (Project?) -> Unit, onBack: () -> Unit) {
    val http = vm.session.http
    var name by rememberSaveable { mutableStateOf(original?.name.orEmpty()) }
    var description by rememberSaveable { mutableStateOf(original?.description.orEmpty()) }
    var attached by rememberSaveable { mutableStateOf(original?.attached ?: ToolLists()) }
    var limit by rememberSaveable { mutableStateOf(original?.limit ?: ToolLists()) }
    val choices = rememberRemote { Projects.choices(http, vm.session.models) }
    val edited = name != original?.name.orEmpty() || description != original?.description.orEmpty() || attached != (original?.attached ?: ToolLists()) || limit != (original?.limit ?: ToolLists())
    val save = {
        if (name.isNotBlank()) choices.finish {
            val saved = original?.let { Projects.update(http, it.id, name, description, limit, attached) } ?: Projects.create(http, name, description, limit, attached)
            vm.projects.load()
            onDone(saved)
        }
    }
    Section(if (original == null) tr("New project") else tr("Edit project"), onBack, choices, edited = edited, button = {
        ActionButton(tr("Save"), Icons.Outlined.Save) { save() }
    }) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 96.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Hint(if (original == null) tr("Name it and say what it is for. You can add memory and tools afterwards.") else tr("Change the name, the description or the tools."))
            Field(name.take(NAME_MAX), { name = it.take(NAME_MAX) }, tr("Name"), Icons.Outlined.Badge)
            Hint(original?.let { tr("Shown in lists. Its folder stays Projects/{} when you rename it.", it.slug) } ?: tr("Shown in lists. The folder is made from the name."))
            if (name.length >= NAME_MAX - 20) Hint(tr("{} of {} characters", name.length, NAME_MAX))
            Field(description, { description = it }, tr("Description"), Icons.AutoMirrored.Outlined.Notes, lines = 3)
            Hint(tr("One or two sentences. The start of it is given to the project's chats as context."))
            ToolEditor(attached, limit, choices.data.orEmpty(), original?.attachedBlocked == true, { attached = it }, { limit = it })
        }
    }
}

/** Talk's Voice project on this server, when Talk has used it: the app marks it and warns before it is archived or deleted. */
fun talkProject(context: Context, http: Http): String? = TalkStore.of(context).project(http.config.baseUrl.trimEnd('/'))

/** "2 hours ago", from a time the server gave; "" when it gave none. */
fun ago(time: String): String = runCatching {
    DateUtils.getRelativeTimeSpanString(OffsetDateTime.parse(time).toInstant().toEpochMilli(), System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString()
}.getOrDefault("")
