package app.localchat.chat

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Notes
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Compress
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DriveFileRenameOutline
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.InputChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.localchat.AppViewModel
import app.localchat.core.tr
import app.localchat.projects.ProjectPicker
import app.localchat.projects.Projects
import app.localchat.ui.AskText
import app.localchat.ui.Confirm
import app.localchat.ui.DeleteItem
import app.localchat.ui.EffortChoice
import app.localchat.ui.Field
import app.localchat.ui.Hint
import app.localchat.ui.LocalDevMode
import app.localchat.ui.NumberField
import app.localchat.ui.OptionalSlider
import app.localchat.ui.Panel
import app.localchat.ui.PanelRow
import app.localchat.ui.Status
import app.localchat.ui.rememberRemote

/** The ⋮ menu of an open chat: rename, its settings, the browser, how full its context is, regenerate, compact, clear and delete. */
@Composable
fun ChatMenu(vm: AppViewModel) {
    val chat = vm.conversation.current ?: return
    var menu by remember { mutableStateOf(false) }
    var dialog by remember { mutableStateOf("") }
    Box {
        IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, tr("Chat options")) }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            val item = @Composable { label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, enabled: Boolean, action: () -> Unit ->
                DropdownMenuItem(text = { Text(label) }, leadingIcon = { Icon(icon, null) }, enabled = enabled, onClick = { menu = false; action() })
            }
            item(tr("Rename"), Icons.Outlined.DriveFileRenameOutline, !vm.conversation.busy) { dialog = "rename" }
            item(tr("Chat settings"), Icons.Outlined.Tune, true) { dialog = "settings" }
            if (chat.id !in vm.local.browsing) item(tr("Use the browser in this chat"), Icons.Outlined.Language, vm.canBrowse) { dialog = "browser" }
            if (vm.hasContext(chat)) DropdownMenuItem(
                text = { Text(tr("Show context and speed")) }, leadingIcon = { Box(Modifier.size(24.dp), Alignment.Center) { Ring(vm.conversation.stats) } },
                trailingIcon = vm.conversation.stats.percent?.let { { Text("$it%") } }, onClick = { menu = false; dialog = "context" },
            )
            item(tr("Regenerate last reply"), Icons.Outlined.Refresh, !vm.conversation.busy && vm.conversation.lines.isNotEmpty()) { vm.conversation.regenerate() }
            item(tr("Compact conversation"), Icons.Outlined.Compress, !vm.conversation.busy && !vm.conversation.compacting) { vm.conversation.compact() }
            HorizontalDivider()
            item(tr("Clear conversation"), Icons.Outlined.CleaningServices, !vm.conversation.busy) { dialog = "clear" }
            DeleteItem(tr("Delete chat")) { menu = false; dialog = "delete" }
        }
        if (dialog == "context") ContextBubble(vm) { dialog = "" }
    }
    val close = { dialog = "" }
    when (dialog) {
        "rename" -> AskText(tr("Rename chat"), tr("Name"), Icons.Outlined.DriveFileRenameOutline, initial = chat.title, action = tr("Rename"), onDismiss = close, onDone = { close(); vm.rename(chat, it) }, suggest = { vm.chatList.suggestTitle(chat) })
        "browser" -> AskBrowser(vm, close)
        "settings" -> ChatSettingsSheet(vm, onDismiss = close)
        "clear" -> Confirm(tr("Clear this conversation?"), tr("The model forgets everything said so far. The chat stays, empty."), tr("Clear"), onConfirm = { close(); vm.conversation.clear() }, onDismiss = close)
        "delete" -> Confirm(tr("Delete this chat?"), tr("This removes the conversation from the server."), tr("Delete"), onConfirm = { close(); vm.delete(chat) }, onDismiss = close)
    }
}

/** How the model behaves in this chat only: extra instructions, creativity, thinking effort; more in developer mode. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChatSettingsSheet(vm: AppViewModel, onDismiss: () -> Unit) {
    val remote = rememberRemote { vm.conversation.settings() }
    var edits by rememberSaveable { mutableStateOf<ChatSettings?>(null) }
    val dev = LocalDevMode.current
    ModalBottomSheet(onDismissRequest = onDismiss) {
        val set = { next: ChatSettings -> edits = next }
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 24.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Text(tr("Chat settings"), style = MaterialTheme.typography.titleLarge)
            Status(remote)
            // Without what the server has there is nothing to save: empty fields would replace it.
            val current = edits ?: remote.data ?: return@Column
            if (!vm.projects.off) ChatProjects(vm)
            Hint(tr("These apply to this chat only, from the next reply on."))
            Field(current.systemPrompt, { set(current.copy(systemPrompt = it)) }, tr("Extra instructions"), Icons.AutoMirrored.Outlined.Notes, lines = 3)
            OptionalSlider(tr("Creativity"), tr("Lower is more focused, higher is more inventive."), current.temperature, 0f..2f, 0.7) { set(current.copy(temperature = it)) }
            EffortChoice(current.reasoningEffort) { set(current.copy(reasoningEffort = it)) }
            if (dev) {
                OptionalSlider(tr("Top P"), tr("Only the likeliest words that add up to this share are considered."), current.topP, 0.01f..1f, 0.9) { set(current.copy(topP = it)) }
                NumberField(tr("Top K (empty for default)"), current.topK) { set(current.copy(topK = it)) }
                NumberField(tr("Context size in tokens (empty for the model's)"), current.contextSize.takeIf { it > 0 }) { set(current.copy(contextSize = it ?: 0)) }
            }
            Button(onClick = { remote.act { vm.conversation.saveSettings(current); onDismiss() } }, enabled = !remote.busy, modifier = Modifier.fillMaxWidth()) { Text(tr("Save")) }
        }
    }
}

/**
 * The chat's project and the other projects it reads from. Both change on the server at once, not on
 * Save. Moving needs no reply running; the tool switches already set in the chat stay as they are.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChatProjects(vm: AppViewModel) {
    val chat = vm.conversation.current ?: return
    var picking by remember { mutableStateOf("") }
    val name = { id: String -> vm.projects.named(id)?.name ?: tr("A removed project") }
    Panel(tr("Project"), Icons.Outlined.Folder, if (chat.projectId.isEmpty()) tr("No project") else name(chat.projectId)) {
        PanelRow(
            tr("Home project"),
            if (vm.conversation.busy) tr("Wait for the reply to finish.") else tr("Its files, memory and tool choices apply here. Switches you set in this chat stay."),
            onClick = { picking = "home" }.takeUnless { vm.conversation.busy },
        )
        Text(tr("Also reads from"), style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            chat.pulled.forEach { id ->
                InputChip(
                    selected = false,
                    onClick = { vm.conversation.pull(chat.pulled - id) },
                    label = { Text(name(id)) },
                    trailingIcon = { Icon(Icons.Outlined.Close, tr("Stop reading from {}", name(id)), Modifier.size(InputChipDefaults.IconSize)) },
                )
            }
            if (chat.pulled.size < Projects.PULL_MAX) AssistChip(onClick = { picking = "pull" }, label = { Text(tr("Add")) }, leadingIcon = { Icon(Icons.Outlined.Add, null) })
        }
    }
    val close = { picking = "" }
    when (picking) {
        "home" -> ProjectPicker(tr("Move this chat to"), vm.projects.usable, chat.projectId, tr("No project"), onDismiss = close, onPick = { close(); vm.conversation.moveTo(it?.id.orEmpty()) })
        "pull" -> ProjectPicker(
            tr("Also read from"), vm.projects.readable.filter { it.id != chat.projectId && it.id !in chat.pulled }, null, null,
            onDismiss = close, onPick = { picked -> close(); picked?.let { vm.conversation.pull(chat.pulled + it.id) } },
        )
    }
}
