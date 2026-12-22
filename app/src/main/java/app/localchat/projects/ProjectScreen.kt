package app.localchat.projects

import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.NoteAdd
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material.icons.outlined.SmartToy
import androidx.compose.material.icons.outlined.Unarchive
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.localchat.AppViewModel
import app.localchat.agents.Agent
import app.localchat.chat.Chat
import app.localchat.core.Page
import app.localchat.core.Place
import app.localchat.core.Trail
import app.localchat.core.optional
import app.localchat.core.tr
import app.localchat.files.Files
import app.localchat.phone.PinButton
import app.localchat.ui.Confirm
import app.localchat.ui.ErrorBanner
import app.localchat.ui.Field
import app.localchat.ui.Hint
import app.localchat.ui.Item
import app.localchat.ui.Section
import app.localchat.ui.Status
import app.localchat.ui.TextEditor
import app.localchat.ui.rememberRemote

/** The project page's tabs, in the web interface's order. */
private val tabs get() = listOf(tr("Overview"), tr("Chats"), tr("Files"), tr("Memory"), tr("Skills"), tr("Tool defaults"), tr("Agents"), tr("Automations"), tr("Connections"))

/**
 * One project (mockups C to F, J): its name and state, Edit, a menu to archive, restore or delete it,
 * and its tabs. A broken project shows only why and Delete; an archived one says so and offers Restore.
 * Archive and Delete warn about the Voice project of Talk.
 */
@Composable
fun ProjectScreen(vm: AppViewModel, id: String, go: (Page) -> Unit, onBack: () -> Unit) {
    val http = vm.session.http
    val remote = rememberRemote { Projects.get(http, id) }
    var tab by rememberSaveable { mutableStateOf(0) }
    var asking by remember { mutableStateOf("") }
    var editing by rememberSaveable { mutableStateOf(false) }
    val project = remote.data
    // Tool defaults changed and not saved yet: kept while other tabs are read.
    var tools by rememberSaveable { mutableStateOf<Pair<ToolLists, ToolLists>?>(null) }
    if (editing && project != null) return ProjectEditor(vm, project, onDone = { editing = false; remote.reload() }, onBack = { editing = false })
    val usedByTalk = id == talkProject(LocalContext.current, http)
    val chat = { chat: Chat -> vm.open(chat); go(Trail.HOME) }
    Section(project?.name ?: tr("Project"), onBack, remote, edited = tools != null, actions = {
        if (project != null) {
            PinButton(project.name, Page(Place.PROJECT, project.id))
            if (project.active) IconButton(onClick = { editing = true }) { Icon(Icons.Outlined.Edit, tr("Edit project")) }
            ProjectMenu(project, onArchive = { if (usedByTalk) asking = "archive" else remote.act { Projects.archive(http, id) } }, onRestore = { remote.act { Projects.restore(http, id) } }, onDelete = { asking = "delete" })
        }
    }) {
        project ?: return@Section
        Header(project, onRestore = { remote.act { Projects.restore(http, id) } })
        if (project.broken) return@Section
        PrimaryScrollableTabRow(selectedTabIndex = tab, edgePadding = 12.dp, containerColor = MaterialTheme.colorScheme.background) {
            tabs.forEachIndexed { index, title -> Tab(selected = tab == index, onClick = { tab = index }, text = { Text(title) }) }
        }
        Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            when (tabs[tab]) {
                tr("Overview") -> Overview(vm, project, onTab = { tab = tabs.indexOf(it) }, onChat = chat, onStart = { vm.conversation.newChat(project = project); go(Trail.HOME) })
                tr("Chats") -> ChatsTab(vm, project, onChat = chat)
                tr("Files") -> ProjectFiles(http, project) { folder, path -> go(if (folder) Page(Place.FILES, path, if (path == project.files) tr("Files of {}", project.name) else Files.name(path)) else Page(Place.FILE, path)) }
                tr("Memory") -> MemoryTab(vm, project)
                tr("Skills") -> ProjectSkills(http, project, onNew = { go(Page(Place.SKILL, "", "", "project=${project.id}")) }, onOpen = { go(Page(Place.SKILL, it.names)) })
                tr("Tool defaults") -> ToolsTab(vm, project, tools, onEdit = { tools = it }, onSaved = { tools = null; remote.reload() })
                tr("Agents") -> AgentsTab(vm, project, onNew = { go(Page(Place.AGENT, "", project.id)) }, onChat = { agent -> vm.conversation.newChat(agent); go(Trail.HOME) })
                tr("Automations") -> ProjectAutomations(http, project, onNew = { go(Page(Place.AUTOMATION, "", it.id)) }, onOpen = { go(Page(Place.AUTOMATION, it)) }, onChat = vm::openChat)
                tr("Connections") -> ProjectConnections(http, project)
            }
        }
    }
    val close = { asking = "" }
    when (asking) {
        "archive" -> Confirm(
            tr("Archive “{}”?", project?.name), tr("Talk keeps its talks in this project. If you archive it, the next talk restores it."), tr("Archive"),
            onConfirm = { close(); remote.act { Projects.archive(http, id) } }, onDismiss = close,
        )
        "delete" -> project?.let { DeleteProject(vm, it, usedByTalk, onConfirm = { close(); vm.projects.delete(it); onBack() }, onDismiss = close) }
    }
}

/** The ⋮ menu: Archive or Restore, then Delete. */
@Composable
private fun ProjectMenu(project: Project, onArchive: () -> Unit, onRestore: () -> Unit, onDelete: () -> Unit) = Box {
    var open by remember { mutableStateOf(false) }
    IconButton(onClick = { open = true }) { Icon(Icons.Outlined.MoreVert, tr("More actions for {}", project.name)) }
    DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
        if (project.archived) DropdownMenuItem(text = { Text(tr("Restore")) }, leadingIcon = { Icon(Icons.Outlined.Unarchive, null) }, onClick = { open = false; onRestore() })
        if (project.active) DropdownMenuItem(text = { Text(tr("Archive")) }, leadingIcon = { Icon(Icons.Outlined.Inventory2, null) }, onClick = { open = false; onArchive() })
        HorizontalDivider()
        DropdownMenuItem(
            text = { Text(tr("Delete"), color = MaterialTheme.colorScheme.error) },
            leadingIcon = { Icon(Icons.Outlined.Delete, null, tint = MaterialTheme.colorScheme.error) },
            onClick = { open = false; onDelete() },
        )
    }
}

/** What the project is for, its state and last change, and a note when it is archived or broken. */
@Composable
private fun Header(project: Project, onRestore: () -> Unit) = Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
    if (project.description.isNotBlank()) Hint(project.description)
    Hint(listOfNotNull(project.status.replaceFirstChar(Char::uppercase), ago(project.updated).takeIf(String::isNotEmpty)?.let { tr("updated {}", it) }).joinToString(" · "))
    when {
        project.broken -> ErrorBanner(tr("This project needs repair: {}. You can delete it from the menu.", project.error.ifBlank { tr("its folder is damaged") }))
        project.archived -> Row(verticalAlignment = Alignment.CenterVertically) {
            Hint(tr("This project is archived: no new chats, and its agents are paused."))
            TextButton(onClick = onRestore) { Text(tr("Restore")) }
        }
    }
}

/**
 * Delete asks first and says what it touches, as on the web: agents that stop, their triggers, chats
 * that lose the project. Talk's project warns that a new one will be made. The delete then waits out Undo.
 */
@Composable
private fun DeleteProject(vm: AppViewModel, project: Project, usedByTalk: Boolean, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    var triggers by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(project.id) { triggers = runCatching { Projects.triggerCount(vm.session.http, project.id) }.getOrNull() }
    val effects = listOfNotNull(
        tr("Agents that stop working: {}", project.agentCount).takeIf { project.agentCount > 0 },
        triggers?.takeIf { it > 0 }?.let { tr("Triggers of those agents that stop: {}", it) },
        tr("Chats that keep their record but lose the project: {}", project.chatCount).takeIf { project.chatCount > 0 },
        tr("Talk keeps its talks here: the next talk makes a new Voice project.").takeIf { usedByTalk },
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Outlined.Delete, null) },
        title = { Text(tr("Delete “{}”?", project.name.take(60))) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(tr("Its folder, with its files and memory, goes to the server's Trash. You can undo for a few seconds."))
                effects.ifEmpty { listOf(tr("No agents, triggers or chats depend on this project.")) }.forEach { Text("• $it") }
            }
        },
        confirmButton = { TextButton(onClick = onConfirm) { Text(tr("Delete"), color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Cancel")) } },
    )
}

/** A rounded card of the project page with an optional heading and link. */
@Composable
private fun Block(title: String = "", link: String = "", onLink: () -> Unit = {}, content: @Composable ColumnScope.() -> Unit) = Card(
    shape = MaterialTheme.shapes.extraLarge,
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    modifier = Modifier.fillMaxWidth(),
) {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (title.isNotEmpty()) Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            if (link.isNotEmpty()) TextButton(onClick = onLink) { Text(link) }
        }
        content()
    }
}

/** Start here, the counts, three recent chats and the start of the memory. */
@Composable
private fun Overview(vm: AppViewModel, project: Project, onTab: (String) -> Unit, onChat: (Chat) -> Unit, onStart: () -> Unit) {
    val http = vm.session.http
    val chats = rememberRemote { Projects.chats(http, project.id) }
    val memory = rememberRemote { optional(ProjectMemory()) { Projects.memory(http, project.id) } }
    Block(tr("Start here")) {
        Hint(if (project.archived) tr("Restore the project to start chats in it.") else tr("A new chat gets this project's files, memory and tool choices."))
        Button(onClick = onStart, enabled = project.active) {
            Icon(Icons.AutoMirrored.Outlined.Chat, null, Modifier.padding(end = 8.dp))
            Text(tr("Start chat in this project"))
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(
            project.chatCount to tr("Chats"),
            project.agentCount to tr("Agents"),
            (memory.data?.files?.size ?: 0) to tr("Memory"),
            (project.attached.count + project.limit.count) to tr("Tools"),
        ).forEach { (count, label) -> Stat(count, label, Modifier.weight(1f)) }
    }
    Block(tr("Recent chats"), link = chats.data?.size?.takeIf { it > 3 }?.let { tr("All {} chats", it) }.orEmpty(), onLink = { onTab(tr("Chats")) }) {
        Status(chats)
        val recent = chats.data.orEmpty().take(3)
        if (chats.data != null && recent.isEmpty()) Hint(tr("No chats in this project yet."))
        recent.forEach { ChatItem(it) { onChat(it) } }
    }
    Block(tr("Project memory"), link = tr("Open"), onLink = { onTab(tr("Memory")) }) {
        Text("index.md", style = MaterialTheme.typography.labelMedium, fontFamily = FontFamily.Monospace)
        val start = memory.data?.index.orEmpty().lines().filter { it.isNotBlank() && !it.trimStart().startsWith("#") }.take(4).joinToString(" ")
        Status(memory)
        if (start.isBlank()) { if (memory.data != null) Hint(tr("Nothing in the memory yet.")) } else Text(start, maxLines = 4, overflow = TextOverflow.Ellipsis)
    }
}

/** One count of the Overview. */
@Composable
private fun Stat(count: Int, label: String, modifier: Modifier) = Card(
    modifier,
    shape = MaterialTheme.shapes.large,
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
) {
    Column(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("$count", style = MaterialTheme.typography.titleLarge)
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** A chat of the project; an agent's chat carries its mark. */
@Composable
private fun ChatItem(chat: Chat, onOpen: () -> Unit) =
    Item(chat.title.ifBlank { tr("Untitled chat") }, if (chat.agentId.isNotEmpty()) Icons.Outlined.SmartToy else Icons.AutoMirrored.Outlined.Chat, ago(chat.updated), onClick = onOpen)

/** Every chat of the project, newest first. */
@Composable
private fun ChatsTab(vm: AppViewModel, project: Project, onChat: (Chat) -> Unit) {
    val chats = rememberRemote { Projects.chats(vm.session.http, project.id) }
    Status(chats)
    if (chats.data?.isEmpty() == true) Hint(tr("No chats in this project yet."))
    chats.data.orEmpty().forEach { ChatItem(it) { onChat(it) } }
}

/**
 * The memory (mockup D): the index every chat reads and the topic files, each opened in the full-screen
 * editor; a new topic file is named first. Files stop at the server's 16 KB.
 */
@Composable
private fun MemoryTab(vm: AppViewModel, project: Project) {
    val http = vm.session.http
    val memory = rememberRemote { Projects.memory(http, project.id) }
    var editing by rememberSaveable { mutableStateOf<Pair<String, String>?>(null) }
    var naming by remember { mutableStateOf(false) }
    val open = { file: String -> memory.act { editing = file to Projects.memoryText(http, project, file) } }
    Hint(tr("A short index that every chat in the project reads, and topic files it reads when needed. Changes apply to every chat in this project."))
    Status(memory)
    val data = memory.data ?: return
    val context = LocalContext.current
    Block(Projects.INDEX, link = tr("Edit"), onLink = { editing = Projects.INDEX to data.index }) {
        if (data.index.isBlank()) Hint(tr("The index is empty.")) else Text(data.index, maxLines = 8, overflow = TextOverflow.Ellipsis)
    }
    Block(tr("Topic files")) {
        if (data.files.isEmpty()) Hint(tr("No topic files yet."))
        data.files.forEach { file -> Item(file.name, Icons.Outlined.Description, listOf(Formatter.formatShortFileSize(context, file.size), ago(file.modified)).filter(String::isNotEmpty).joinToString(" · "), onClick = { open(file.name) }) }
        OutlinedButton(onClick = { naming = true }) {
            Icon(Icons.Outlined.NoteAdd, null, Modifier.padding(end = 8.dp))
            Text(tr("New topic file"))
        }
    }
    if (naming) NewMemoryFile(data, onDismiss = { naming = false }) { name -> naming = false; editing = name to "" }
    editing?.let { (file, text) ->
        TextEditor(file, text, monospace = true, problem = memory.error, onDismiss = { editing = null }, onDone = { next ->
            memory.act { Projects.saveMemory(http, project, file, text, next); editing = null }
        })
    }
}

/** Asks for a new topic file's name, checked as the server checks it. */
@Composable
private fun NewMemoryFile(memory: ProjectMemory, onDismiss: () -> Unit, onName: (String) -> Unit) {
    var name by remember { mutableStateOf("") }
    val file = name.trim().lowercase().let { if (it.isEmpty() || it.endsWith(".md")) it else "$it.md" }
    val problem = when {
        file.isEmpty() -> tr("Enter a file name.")
        !Projects.validMemoryName(file) || file == Projects.INDEX -> tr("Use lowercase letters, digits, dots, dashes and underscores, ending in .md.")
        memory.files.any { it.name == file } -> tr("A file with this name exists.")
        else -> null
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Outlined.NoteAdd, null) },
        title = { Text(tr("New topic file")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Field(name, { name = it }, tr("File name"), Icons.Outlined.Description)
                Hint(if (name.isBlank()) tr("Lowercase letters, digits, dots, dashes and underscores. It must end in .md.") else problem ?: file)
            }
        },
        confirmButton = { TextButton(onClick = { onName(file) }, enabled = problem == null) { Text(tr("Add")) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Cancel")) } },
    )
}

/** The attached tools and the limit (mockup E), changed here ([edits]: attached, then limit) and sent with Save. An archived project shows them only. */
@Composable
private fun ToolsTab(vm: AppViewModel, project: Project, edits: Pair<ToolLists, ToolLists>?, onEdit: (Pair<ToolLists, ToolLists>?) -> Unit, onSaved: () -> Unit) {
    val http = vm.session.http
    val choices = rememberRemote { Projects.choices(http, vm.session.models) }
    val saved = project.attached to project.limit
    val (attached, limit) = edits ?: saved
    val edit = { next: Pair<ToolLists, ToolLists> -> if (project.active) onEdit(next.takeIf { it != saved }) }
    Status(choices)
    if (!project.active) Hint(tr("Restore the project to change its tool defaults."))
    ToolEditor(attached, limit, choices.data.orEmpty(), project.attachedBlocked, { edit(it to limit) }, { edit(attached to it) })
    if (edits != null) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
        OutlinedButton(onClick = { onEdit(null) }) { Text(tr("Discard")) }
        Button(onClick = { choices.act { Projects.update(http, project.id, project.name, project.description, limit, attached); onSaved() } }) { Text(tr("Save")) }
    }
}

/**
 * The project's agents (mockup F): tap one to chat with it; one that can't start says why, with
 * Reconnect when its folders changed; New agent makes one in this project.
 */
@Composable
private fun AgentsTab(vm: AppViewModel, project: Project, onNew: () -> Unit, onChat: (Agent) -> Unit) {
    val http = vm.session.http
    val agents = rememberRemote { Projects.agents(http, project.id) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) { Hint(tr("A project agent works only in this project's files and memory.")) }
        TextButton(onClick = onNew, enabled = project.active) {
            Icon(Icons.Outlined.Add, null, Modifier.padding(end = 4.dp))
            Text(tr("New agent"))
        }
    }
    Status(agents)
    if (agents.data?.isEmpty() == true) Hint(tr("No agents in this project yet. Make one that chats here and can run on its own."))
    agents.data.orEmpty().forEach { agent ->
        val why = when {
            !agent.unavailable -> null
            project.archived -> tr("Its project is archived. Restore the project to use it.")
            else -> tr("Its project folders changed. Reconnect it to work in this project again.")
        }
        val traits = listOfNotNull(
            agent.model.takeIf(String::isNotBlank),
            if (agent.canEdit) tr("Can edit files") else tr("Read only"),
            tr("Remembers in the project").takeIf { agent.remembers },
        ).joinToString(" · ")
        Item(agent.name, if (agent.remembers) Icons.Outlined.Psychology else Icons.Outlined.SmartToy, why ?: traits,
            onClick = { onChat(Agent(id = agent.id, name = agent.name, model = agent.model, projectId = project.id)) }.takeIf { why == null },
            trailing = {
                if (why != null && project.active) TextButton(onClick = { agents.act { Projects.reconnect(http, agent.id) } }) { Text(tr("Reconnect")) }
            },
        )
    }
}
