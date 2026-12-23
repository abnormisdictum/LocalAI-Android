package app.localchat.projects

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.automirrored.outlined.Notes
import androidx.compose.material.icons.outlined.AccountTree
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Loop
import androidx.compose.material.icons.outlined.Sms
import androidx.compose.material.icons.outlined.SmsFailed
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import app.localchat.AppViewModel
import app.localchat.automations.moment
import app.localchat.core.Http
import app.localchat.core.optional
import app.localchat.core.tr
import app.localchat.core.webPage
import app.localchat.files.Files
import app.localchat.files.Listing
import app.localchat.skills.Skill
import app.localchat.skills.SkillItem
import app.localchat.skills.Skills
import app.localchat.ui.ActionButton
import app.localchat.ui.Group
import app.localchat.ui.Hint
import app.localchat.ui.Item
import app.localchat.ui.ListHeader
import app.localchat.ui.LocalAccess
import app.localchat.ui.Markdown
import app.localchat.ui.NoticeBanner
import app.localchat.ui.Panel
import app.localchat.ui.Section
import app.localchat.ui.Status
import app.localchat.ui.rememberRemote

/** What a tab holds, in a line, with a button that adds to it. */
@Composable
private fun TabHead(hint: String, action: String = "", icon: ImageVector = Icons.Outlined.Add, enabled: Boolean = true, onAction: () -> Unit = {}) = Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
    Column(Modifier.weight(1f)) { Hint(hint) }
    if (action.isNotEmpty()) TextButton(onClick = onAction, enabled = enabled) {
        Icon(icon, null, Modifier.padding(end = 4.dp))
        Text(action)
    }
}

/** What is in the project's folder of files, which its chats and agents work with; [onOpen] leads to the files page for it. */
@Composable
fun ProjectFiles(http: Http, project: Project, onOpen: (folder: Boolean, path: String) -> Unit) {
    val files = rememberRemote { optional(Listing()) { Files.list(http, project.files) } }
    TabHead(tr("The project's chats and agents work with these files."), if (project.active) tr("Add or change") else tr("Open"), Icons.Outlined.Folder) { onOpen(true, project.files) }
    Status(files)
    val all = files.data?.let { it.own + it.managed }.orEmpty()
    if (files.data != null && all.isEmpty()) Hint(tr("No files yet."))
    Group(all) { Item(it.name, if (it.folder) Icons.Outlined.Folder else Icons.Outlined.Description, ago(it.modified), onClick = { onOpen(it.folder, it.path) }) }
}

/** The skills that only this project's chats and agents have. */
@Composable
fun ProjectSkills(http: Http, project: Project, onNew: () -> Unit, onOpen: (Skill) -> Unit) {
    val skills = rememberRemote { Skills.list(http, project.id) }
    TabHead(tr("Only this project's chats and agents have these skills."), tr("New skill"), enabled = project.active && !project.skillsBlocked, onAction = onNew)
    if (project.skillsBlocked) NoticeBanner(tr("These skills are off while someone else may change the project's folder."))
    Status(skills)
    if (skills.data?.isEmpty() == true) Hint(tr("No skills of its own yet."))
    Group(skills.data.orEmpty()) { skill -> SkillItem(skill) { onOpen(skill) } }
}

/** What runs by itself with this project's agents, and what its chats repeat; [onNew] gets the agent a new automation starts with. */
@Composable
fun ProjectAutomations(http: Http, project: Project, onNew: (ProjectAgent) -> Unit, onOpen: (String) -> Unit, onChat: (String) -> Unit) {
    val may = LocalAccess.current.can("triggers")
    val work = rememberRemote { Projects.work(http, project.id) to Projects.agents(http, project.id).filterNot(ProjectAgent::unavailable) }
    val (all, agents) = work.data ?: (null to emptyList())
    TabHead(tr("What runs by itself with this project's agents."), if (may) tr("New automation") else "", enabled = project.active && agents.isNotEmpty()) { onNew(agents.first()) }
    Status(work)
    all ?: return
    if (project.archived) Hint(tr("The project is archived, so nothing here runs."))
    else if (agents.isEmpty()) Hint(tr("Make an agent in this project first: an automation needs one."))
    if (all.automations.isEmpty() && all.loops.isEmpty()) Hint(tr("Nothing runs by itself here yet."))
    Group(all.automations) {
        val how = if (!it.on) tr("Off") else moment(it.next).let { next -> if (next.isEmpty()) tr("On") else tr("Next: {}", next) }
        Item(it.name, if (it.steps) Icons.Outlined.AccountTree else Icons.Outlined.Bolt, listOf(how, it.agent).filter(String::isNotBlank).joinToString(" · "), onClick = { onOpen(it.key) }.takeIf { _ -> may })
    }
    if (all.loops.isNotEmpty()) ListHeader(tr("Repeated in chats"))
    Group(all.loops) { Item(it.prompt, Icons.Outlined.Loop, listOf(it.chatTitle, it.state).filter(String::isNotBlank).joinToString(" · "), onClick = { onChat(it.chat) }) }
}

/** The chat apps where an agent of this project answers. They are connected on LocalAI's web page. */
@Composable
fun ProjectConnections(http: Http, project: Project) {
    val browser = LocalUriHandler.current
    val apps = rememberRemote { Projects.connections(http, project.id) }
    TabHead(tr("Chat apps where an agent of this project answers."))
    Status(apps)
    if (apps.data?.isEmpty() == true) Hint(tr("No chat app is connected to this project's agents."))
    Group(apps.data.orEmpty()) { Item(it.name.ifBlank { it.kind }, if (it.on) Icons.Outlined.Sms else Icons.Outlined.SmsFailed, listOf(if (it.on) tr("On") else tr("Off"), it.kind, it.agent).filter(String::isNotBlank).distinct().joinToString(" · ")) }
    http.webPage(Http.path("/app/projects", project.id) + "?tab=connections")?.let { page -> TextButton(onClick = { browser.openUri(page) }) { Text(tr("Connect one on the web page")) } }
}

/** A project someone else shares with the person: what it is for and its memory, to read only, and a chat that reads from it. */
@Composable
fun SharedProjectScreen(vm: AppViewModel, id: String, onBack: () -> Unit) {
    val project = vm.projects.shared.find { it.id == id }
    val memory = rememberRemote { Projects.sharedMemory(vm.session.http, id) }
    Section(project?.name ?: tr("Project"), onBack, memory, button = {
        if (project != null) ActionButton(tr("Chat with it"), Icons.AutoMirrored.Outlined.Chat) { vm.chatReading(project) }
    }) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 96.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (project != null) Hint(listOf(project.description, tr("Shared by {}. A chat can read its files and memory; only its owner changes the project.", project.owner)).filter(String::isNotBlank).joinToString("\n\n"))
            memory.data?.let { data ->
                Panel(tr("Memory"), Icons.AutoMirrored.Outlined.Notes, if (data.files.isEmpty()) "" else tr("And {}", data.files.joinToString { it.name })) {
                    if (data.index.isBlank()) Hint(tr("Nothing in the memory yet.")) else Markdown(data.index)
                }
            }
        }
    }
}
