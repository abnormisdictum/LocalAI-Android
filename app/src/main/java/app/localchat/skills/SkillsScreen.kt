package app.localchat.skills

import android.content.ContentResolver
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.automirrored.outlined.Notes
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.Badge
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FileUpload
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material.icons.outlined.People
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.SaveAlt
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.localchat.AppViewModel
import app.localchat.chat.pending
import app.localchat.core.Http
import app.localchat.core.Page
import app.localchat.core.Place
import app.localchat.core.optional
import app.localchat.core.tr
import app.localchat.files.TakeoutStatus
import app.localchat.files.rememberTakeout
import app.localchat.files.what
import app.localchat.ui.ActionButton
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
import app.localchat.ui.Markdown
import app.localchat.ui.NoticeBanner
import app.localchat.ui.Panel
import app.localchat.ui.Section
import app.localchat.ui.SwitchRow
import app.localchat.ui.rememberRemote
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The skills of the person's chats and agents (mockup B5), by where they come from: read one, use it, write or import one. */
@Composable
fun SkillsScreen(http: Http, go: (Page) -> Unit, onBack: () -> Unit) {
    val remote = rememberRemote { Skills.list(http) }
    val place = rememberLazyListState()
    var words by rememberSaveable { mutableStateOf("") }
    var writing by rememberSaveable { mutableStateOf<SkillDraft?>(null) }
    var imported by rememberSaveable { mutableStateOf("") }
    val resolver = LocalContext.current.contentResolver
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) remote.act {
            val file = resolver.pending(uri)
            if (file.name.endsWith(".zip", ignoreCase = true)) imported = Skills.import(http, file.upload(resolver)).joinToString()
            else writing = SkillDraft.of(resolver.text(uri), file.name)
        }
    }
    writing?.let { return SkillEditor(http, it, onDone = { writing = null; remote.reload() }, onBack = { writing = null }) }
    Section(tr("Skills"), onBack, remote, button = {
        AddSkill(onWrite = { writing = SkillDraft() }, onImport = { picker.launch(arrayOf("*/*")) })
    }) {
        if (imported.isNotEmpty()) NoticeBanner(tr("Added {}. If it came with scripts, they are only stored: read them before you use it.", imported), tr("OK")) { imported = "" }
        LazyColumn(state = place, contentPadding = ListPadding) {
            item { Hint(tr("A skill is a set of instructions that the model opens when it needs them. Use one yourself with / in a chat.")) }
            if (remote.data.orEmpty().size > FEW) item { FilterField(words, { words = it }, tr("Search skills")) }
            val shown = remote.data.orEmpty().filter { words.trim() in it.name || it.description.contains(words.trim(), ignoreCase = true) }
            shown.groupBy(Skill::source).forEach { (source, skills) ->
                item(key = source) { ListHeader(source.title) }
                items(skills, key = Skill::key) { skill -> SkillItem(skill) { go(Page(Place.SKILL, skill.names)) } }
            }
            if (remote.data?.isEmpty() == true) item { Box(Modifier.padding(vertical = 48.dp)) { EmptyState(Icons.Outlined.AutoStories, tr("No skills yet. Write one, or import one from this phone.")) } }
            else if (remote.data != null && shown.isEmpty()) item { Hint(tr("No skill matches.")) }
        }
    }
}

/** From this many skills on, the list can be searched. */
private const val FEW = 8

@Composable
fun SkillItem(skill: Skill, onClick: () -> Unit) =
    Item(skill.name, Icons.Outlined.AutoStories, listOf(skill.state, skill.from, skill.description).filter(String::isNotBlank).joinToString(" · "), onClick = onClick)

@Composable
private fun AddSkill(onWrite: () -> Unit, onImport: () -> Unit) = Box {
    var open by remember { mutableStateOf(false) }
    ActionButton(tr("Add"), Icons.Outlined.Add) { open = true }
    DropdownMenu(open, onDismissRequest = { open = false }) {
        DropdownMenuItem({ Text(tr("Write a skill")) }, onClick = { open = false; onWrite() }, leadingIcon = { Icon(Icons.Outlined.Edit, null) })
        DropdownMenuItem({ Text(tr("Import a .md or .zip file")) }, onClick = { open = false; onImport() }, leadingIcon = { Icon(Icons.Outlined.FileUpload, null) })
    }
}

/** The text of the document at [uri], refused when it is far longer than a skill. */
private suspend fun ContentResolver.text(uri: Uri): String = withContext(Dispatchers.IO) {
    val bytes = checkNotNull(openInputStream(uri)) { tr("This file can no longer be read.") }.use { it.readNBytesUpTo(LONGEST + 1) }
    check(bytes.size <= LONGEST) { tr("This file is too long for a skill.") }
    bytes.decodeToString()
}

/** At most [count] bytes; Android before 13 has no readNBytes. */
private fun java.io.InputStream.readNBytesUpTo(count: Int): ByteArray {
    val bytes = ByteArray(count)
    var got = 0
    while (got < count) got += read(bytes, got, count - got).takeIf { it > 0 } ?: break
    return bytes.copyOf(got)
}

private const val LONGEST = 256 * 1024

/** The skill that [page] names; the form of a new one of a project when it only names that. */
@Composable
fun SkillPage(vm: AppViewModel, page: Page, onBack: () -> Unit) {
    val http = vm.session.http
    val project = page.names.getOrElse(2) { "" }.substringAfter("project=", "")
    if (page.isNew) return SkillEditor(http, SkillDraft(source = SkillSource.PROJECT, project = project), onDone = onBack, onBack = onBack)
    val remote = rememberRemote { Skills.find(http, page.names) to true }
    // An archived project's skills stay as they are.
    val fixed = vm.projects.named(project)?.active == false
    val skill = remote.data?.first?.let { if (fixed) it.copy(editable = false, removable = false) else it }
    if (skill != null) SkillView(vm, skill, onBack)
    else Section(page.names.getOrElse(1) { tr("Skill") }, onBack, remote) { if (remote.data != null) EmptyState(Icons.Outlined.AutoStories, tr("This skill is gone.")) }
}

/** One skill with its instructions: use it in a new chat, change it, save it to the phone or delete it, as far as the person may. */
@Composable
private fun SkillView(vm: AppViewModel, skill: Skill, onBack: () -> Unit) {
    val http = vm.session.http
    // The server gives no text for some sources, such as the .skills folders of the person's files.
    val remote = rememberRemote { optional(SkillDraft(skill.name, skill.description, isNew = false)) { Skills.open(http, skill) } }
    val takeout = rememberTakeout(http)
    var editing by rememberSaveable { mutableStateOf<SkillDraft?>(null) }
    editing?.let { return SkillEditor(http, it, onDone = { editing = null; remote.reload() }, onBack = { editing = null }) }
    val text = remote.data
    Section(skill.name, onBack, remote, actions = {
        if (text != null && skill.editable) IconButton(onClick = { editing = text }) { Icon(Icons.Outlined.Edit, tr("Edit {}", skill.name)) }
        if (skill.source == SkillSource.PERSONAL && !skill.broken) IconButton(onClick = { takeout.save(Skills.parcel(skill)) }) { Icon(Icons.Outlined.SaveAlt, tr("Save to this phone")) }
        if (skill.removable) DeleteButton(skill.name) { remote.finish { Skills.delete(http, skill); onBack() } }
    }, button = {
        // A skill of a project works in the project's own chats only.
        if (skill.state.isEmpty() || skill.state == tr("New")) if (skill.source != SkillSource.PROJECT && skill.source != SkillSource.AGENT) ActionButton(tr("Use in a chat"), Icons.AutoMirrored.Outlined.Chat) { vm.useSkill(skill.name) }
    }) {
        TakeoutStatus(takeout)
        text ?: return@Section
        Column(Modifier.verticalScroll(rememberScrollState()).fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 96.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Hint(listOf(skill.source.title + if (skill.from.isEmpty()) "" else ": ${skill.from}", skill.state).filter(String::isNotEmpty).joinToString(" · "))
            Panel(tr("When it is used"), Icons.Outlined.Lightbulb) { Text(text.description) }
            if (text.body.isNotBlank()) Panel(tr("Instructions"), Icons.AutoMirrored.Outlined.Notes) { Markdown(text.body) }
        }
    }
}

/** Writes a new skill or changes one; a skill keeps its name. */
@Composable
private fun SkillEditor(http: Http, original: SkillDraft, onDone: () -> Unit, onBack: () -> Unit) {
    var draft by rememberSaveable { mutableStateOf(original) }
    var problem by remember { mutableStateOf<String?>(null) }
    val saving = rememberRemote { }
    val change = { new: SkillDraft -> draft = new; problem = null }
    Section(if (original.isNew) tr("New skill") else original.name, onBack, saving, edited = draft != original, button = {
        ActionButton(tr("Save"), Icons.Outlined.Save) { problem = draft.problem; if (problem == null) saving.finish { Skills.save(http, draft); onDone() } }
    }) {
        problem?.let { ErrorBanner(it) }
        Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 96.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (original.isNew) {
                Field(draft.name, { change(draft.copy(name = it.lowercase().replace(' ', '-'))) }, tr("Name, such as weekly-review"), Icons.Outlined.Badge)
                Hint(tr("You use it in a chat as /{}.", draft.name.ifEmpty { "weekly-review" }))
            }
            Field(draft.description, { change(draft.copy(description = it)) }, tr("When to use it"), Icons.Outlined.Lightbulb, lines = 2)
            Hint(tr("The model reads only this line until the skill fits, so say what it does and when."))
            Field(draft.body, { change(draft.copy(body = it)) }, tr("Instructions"), Icons.AutoMirrored.Outlined.Notes, lines = 8)
            if (original.isNew && original.project.isEmpty() && LocalAccess.current.admin) SwitchRow(tr("For everyone"), tr("Everyone on your server gets this skill."), Icons.Outlined.People, on = draft.source == SkillSource.SHARED) {
                change(draft.copy(source = if (it) SkillSource.SHARED else SkillSource.PERSONAL))
            }
        }
    }
}
