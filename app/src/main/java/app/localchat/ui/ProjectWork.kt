package app.localchat.ui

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
import app.localchat.Files
import app.localchat.Listing
import app.localchat.Project
import app.localchat.ProjectAgent
import app.localchat.Projects
import app.localchat.ServerConfig
import app.localchat.Skill
import app.localchat.Skills
import app.localchat.core.webPage
import app.localchat.moment
import app.localchat.optional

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
fun ProjectFiles(config: ServerConfig, project: Project, onOpen: (folder: Boolean, path: String) -> Unit) {
    val files = rememberRemote { optional(Listing()) { Files.list(config, project.files) } }
    TabHead("The project's chats and agents work with these files.", if (project.active) "Add or change" else "Open", Icons.Outlined.Folder) { onOpen(true, project.files) }
    Status(files)
    val all = files.data?.let { it.own + it.managed }.orEmpty()
    if (files.data != null && all.isEmpty()) Hint("No files yet.")
    all.forEach { Item(it.name, if (it.folder) Icons.Outlined.Folder else Icons.Outlined.Description, ago(it.modified), onClick = { onOpen(it.folder, it.path) }) }
}

/** The skills that only this project's chats and agents have. */
@Composable
fun ProjectSkills(config: ServerConfig, project: Project, onNew: () -> Unit, onOpen: (Skill) -> Unit) {
    val skills = rememberRemote { Skills.list(config, project.id) }
    TabHead("Only this project's chats and agents have these skills.", "New skill", enabled = project.active && !project.skillsBlocked, onAction = onNew)
    if (project.skillsBlocked) NoticeBanner("These skills are off while someone else may change the project's folder.")
    Status(skills)
    if (skills.data?.isEmpty() == true) Hint("No skills of its own yet.")
    skills.data.orEmpty().forEach { skill -> SkillItem(if (project.active) skill else skill.copy(editable = false, removable = false)) { onOpen(if (project.active) skill else skill.copy(editable = false, removable = false)) } }
}

/** What runs by itself with this project's agents, and what its chats repeat; [onNew] gets the agent a new automation starts with. */
@Composable
fun ProjectAutomations(config: ServerConfig, project: Project, onNew: (ProjectAgent) -> Unit, onOpen: (String) -> Unit, onChat: (String) -> Unit) {
    val may = LocalAccess.current.can("triggers")
    val work = rememberRemote { Projects.work(config, project.id) to Projects.agents(config, project.id).filterNot(ProjectAgent::unavailable) }
    val (all, agents) = work.data ?: (null to emptyList())
    TabHead("What runs by itself with this project's agents.", if (may) "New automation" else "", enabled = project.active && agents.isNotEmpty()) { onNew(agents.first()) }
    Status(work)
    all ?: return
    if (project.archived) Hint("The project is archived, so nothing here runs.")
    else if (agents.isEmpty()) Hint("Make an agent in this project first: an automation needs one.")
    if (all.automations.isEmpty() && all.loops.isEmpty()) Hint("Nothing runs by itself here yet.")
    all.automations.forEach {
        val how = if (!it.on) "Off" else moment(it.next).let { next -> if (next.isEmpty()) "On" else "Next: $next" }
        Item(it.name, if (it.steps) Icons.Outlined.AccountTree else Icons.Outlined.Bolt, listOf(how, it.agent).filter(String::isNotBlank).joinToString(" · "), onClick = { onOpen(it.key) }.takeIf { _ -> may })
    }
    if (all.loops.isNotEmpty()) ListHeader("Repeated in chats")
    all.loops.forEach { Item(it.prompt, Icons.Outlined.Loop, listOf(it.chatTitle, it.state).filter(String::isNotBlank).joinToString(" · "), onClick = { onChat(it.chat) }) }
}

/** The chat apps where an agent of this project answers. They are connected on LocalAI's web page. */
@Composable
fun ProjectConnections(config: ServerConfig, project: Project) {
    val browser = LocalUriHandler.current
    val apps = rememberRemote { Projects.connections(config, project.id) }
    TabHead("Chat apps where an agent of this project answers.")
    Status(apps)
    if (apps.data?.isEmpty() == true) Hint("No chat app is connected to this project's agents.")
    apps.data.orEmpty().forEach { Item(it.name.ifBlank { it.kind }, if (it.on) Icons.Outlined.Sms else Icons.Outlined.SmsFailed, listOf(if (it.on) "On" else "Off", it.kind, it.agent).filter(String::isNotBlank).distinct().joinToString(" · ")) }
    webPage(config, app.localchat.Api.path("/app/projects", project.id) + "?tab=connections")?.let { page -> TextButton(onClick = { browser.openUri(page) }) { Text("Connect one on the web page") } }
}

/** A project someone else shares with the person: what it is for and its memory, to read only, and a chat that reads from it. */
@Composable
fun SharedProjectScreen(vm: AppViewModel, id: String, onBack: () -> Unit) {
    val project = vm.projects.shared.find { it.id == id }
    val memory = rememberRemote { Projects.sharedMemory(vm.session.config, id) }
    Section(project?.name ?: "Project", onBack, memory, button = {
        if (project != null) ActionButton("Chat with it", Icons.AutoMirrored.Outlined.Chat) { vm.chatReading(project) }
    }) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 96.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (project != null) Hint(listOf(project.description, "Shared by ${project.owner}. A chat can read its files and memory; only its owner changes the project.").filter(String::isNotBlank).joinToString("\n\n"))
            memory.data?.let { data ->
                Panel("Memory", Icons.AutoMirrored.Outlined.Notes, if (data.files.isEmpty()) "" else "And ${data.files.joinToString { it.name }}") {
                    if (data.index.isBlank()) Hint("Nothing in the memory yet.") else Markdown(data.index)
                }
            }
        }
    }
}
