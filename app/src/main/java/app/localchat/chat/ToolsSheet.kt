package app.localchat.chat

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.Bookmark
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.GroupWork
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.SmartToy
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.localchat.AppViewModel
import app.localchat.agents.Agents
import app.localchat.chat.Switch as ToolSwitch
import app.localchat.core.optional
import app.localchat.core.tr
import app.localchat.phone.PhoneSwitches
import app.localchat.ui.AskText
import app.localchat.ui.ErrorBanner
import app.localchat.ui.Hint
import app.localchat.ui.PanelRow
import app.localchat.ui.Status
import app.localchat.ui.rememberRemote
import app.localchat.ui.toggle

/**
 * What this chat can use: where its words can go, then a switch for each tool, skill and helper (saved
 * agent it may hand tasks to). In a new chat the choices go along with its first message.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ToolsSheet(vm: AppViewModel, onDismiss: () -> Unit) {
    val box = remember { vm.toolbox() }
    val saved = rememberRemote { optional(emptyList()) { Agents.list(vm.session.http) } }
    val agents = saved.data.orEmpty()
    var tab by remember { mutableIntStateOf(0) }
    var naming by remember { mutableStateOf(false) }
    LaunchedEffect(box) { box.load() }
    val phone = vm.conversation.current?.id?.let(vm.local::phone).orEmpty()
    val skills = box.rows.filter { it.kind == SwitchKind.SKILL }
    val helpers = box.rows.firstOrNull { it.id == Tools.SAVED_AGENTS }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded))) {
        Row(Modifier.padding(start = 24.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(tr("This chat can use"), style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            if (vm.setups.available && box.rows.isNotEmpty()) TextButton(onClick = { naming = true }) { Text(tr("Save as setup")) }
        }
        PrimaryTabRow(tab, containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
            listOf(tr("Tools"), tr("Skills") + count(skills.count { it.on }), tr("Helpers") + count(agents.size.takeIf { helpers?.on == true } ?: 0), tr("Phone") + count(phone.size)).forEachIndexed { index, title ->
                Tab(tab == index, onClick = { tab = index }, text = { Text(title) })
            }
        }
        Status(box)
        if (tab == 2) Status(saved)
        LazyColumn(Modifier.navigationBarsPadding().padding(horizontal = 16.dp), contentPadding = PaddingValues(top = 12.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            when (tab) {
                0 -> {
                    box.reach?.let { item(key = "reach") { ReachCard(it) } }
                    items(box.rows.filter { it.kind != SwitchKind.SKILL && it.id != Tools.SAVED_AGENTS }, key = { "${it.kind} ${it.id}" }) { SwitchRow(it, icon(it)) { on -> box.set(it, on) } }
                }
                1 -> {
                    if (skills.isEmpty() && !box.busy) item { Hint(tr("No skills on the server yet.")) }
                    items(skills, key = { it.id }) { SwitchRow(it, Icons.Outlined.AutoStories) { on -> box.set(it, on) } }
                }
                2 -> {
                    if (helpers == null) { if (!box.busy) item { Hint(tr("This chat can't hand tasks to saved agents.")) } }
                    else item { SwitchRow(helpers.copy(detail = helpers.detail.ifBlank { tr("The model may hand tasks to your saved agents.") }), Icons.Outlined.SmartToy) { on -> box.set(helpers, on) } }
                    if (helpers?.on == true) items(agents, key = { it.id }) { agent ->
                        PanelRow(agent.name, agent.description.ifBlank { tr("Type /agent {} and a task", agent.name) }, Icons.Outlined.SmartToy)
                    }
                }
                else -> item { PhoneSwitches(vm.phone, phone, free = !vm.conversation.busy, onSet = vm::allowPhone) }
            }
            if (tab != 3) item { Hint(if (box.draft) tr("These apply from your first message.") else tr("Changes apply from the next reply.")) }
        }
    }
    if (naming) AskText(tr("Save as setup"), tr("Name"), Icons.Outlined.Bookmark, action = tr("Save"), onDismiss = { naming = false }, onDone = { naming = false; onDismiss(); vm.saveSetup(it, box.rows) })
}

private fun count(number: Int) = if (number > 0) " $number" else ""

@Composable
private fun Status(box: Toolbox) {
    if (box.busy && box.rows.isEmpty()) LinearProgressIndicator(Modifier.fillMaxWidth())
    box.error?.let { ErrorBanner(it) }
}

/** Where the chat's words can go, in the colour of its risk; tapped open for the reasons. */
@Composable
private fun ReachCard(reach: Reach) {
    var open by remember { mutableStateOf(false) }
    val calm = reach.level == "local"
    Surface(
        shape = MaterialTheme.shapes.large,
        color = if (calm) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.tertiaryContainer,
        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
    ) {
        Row(
            Modifier.clickable(onClickLabel = if (open) tr("Hide the reasons") else tr("Show the reasons")) { open = !open }.padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Icon(Icons.Outlined.Shield, null)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(reach.title, style = MaterialTheme.typography.titleSmall)
                Text(reach.detail, style = MaterialTheme.typography.bodySmall)
                if (open) reach.reasons.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) }
            }
        }
    }
}

/** One thing the chat can use. The whole row switches it; one that can't be switched says why. */
@Composable
private fun SwitchRow(row: ToolSwitch, icon: ImageVector, onSet: (Boolean) -> Unit) {
    val free = row.usable && !row.locked
    ListItem(
        leadingContent = { Icon(icon, null) },
        supportingContent = (if (row.locked) tr("Kept on by LocalAI or this project") else row.detail).takeIf(String::isNotBlank)?.let { { Text(it, maxLines = 2, overflow = TextOverflow.Ellipsis) } },
        trailingContent = { Switch(row.on, onCheckedChange = null, enabled = free) },
        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = Modifier.toggle(row.on, free, onSet),
    ) { Text(row.title, maxLines = 1, overflow = TextOverflow.Ellipsis) }
}

private fun icon(row: ToolSwitch) = when (row.kind) {
    SwitchKind.ADDON -> Icons.Outlined.Extension
    SwitchKind.MCP -> Icons.Outlined.Link
    SwitchKind.SKILL -> Icons.Outlined.AutoStories
    SwitchKind.BUILTIN -> when (row.id) {
        "web" -> Icons.Outlined.Language
        "files" -> Icons.Outlined.Folder
        "collections" -> Icons.AutoMirrored.Outlined.MenuBook
        "media", "localai_client" -> Icons.Outlined.Image
        "memory" -> Icons.Outlined.Psychology
        "history" -> Icons.Outlined.History
        "shell" -> Icons.Outlined.Terminal
        "subagents" -> Icons.Outlined.GroupWork
        else -> Icons.Outlined.Build
    }
}
