package app.localchat.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Notes
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.Compress
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DriveFileRenameOutline
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.localchat.Chats
import app.localchat.ChatSettings
import app.localchat.AppViewModel

/** The ⋮ menu of an open chat: rename, its settings, regenerate, compact, clear and delete. */
@Composable
fun ChatMenu(vm: AppViewModel) {
    val chat = vm.conversation.current ?: return
    var menu by remember { mutableStateOf(false) }
    var dialog by remember { mutableStateOf("") }
    val dev = LocalDevMode.current
    Box {
        IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, "Chat options") }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            val item = @Composable { label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, enabled: Boolean, action: () -> Unit ->
                DropdownMenuItem(text = { Text(label) }, leadingIcon = { Icon(icon, null) }, enabled = enabled, onClick = { menu = false; action() })
            }
            item("Rename", Icons.Outlined.DriveFileRenameOutline, !vm.conversation.busy) { dialog = "rename" }
            item("Chat settings", Icons.Outlined.Tune, true) { dialog = "settings" }
            item("Regenerate last reply", Icons.Outlined.Refresh, !vm.conversation.busy && vm.conversation.lines.isNotEmpty()) { vm.conversation.regenerate() }
            if (dev) item("Compact conversation", Icons.Outlined.Compress, !vm.conversation.busy) { vm.conversation.command(Chats::compact) }
            HorizontalDivider()
            item("Clear conversation", Icons.Outlined.CleaningServices, !vm.conversation.busy) { dialog = "clear" }
            item("Delete chat", Icons.Outlined.Delete, true) { dialog = "delete" }
        }
    }
    val close = { dialog = "" }
    when (dialog) {
        "rename" -> AskText("Rename chat", "Name", Icons.Outlined.DriveFileRenameOutline, initial = chat.title, action = "Rename", onDismiss = close, onDone = { close(); vm.rename(chat, it) }, suggest = { vm.chatList.suggestTitle(chat) })
        "settings" -> ChatSettingsSheet(vm, onDismiss = close)
        "clear" -> Confirm("Clear this conversation?", "The model forgets everything said so far. The chat stays, empty.", "Clear", onConfirm = { close(); vm.conversation.command(Chats::clear) }, onDismiss = close)
        "delete" -> Confirm("Delete this chat?", "This removes the conversation from the server.", "Delete", onConfirm = { close(); vm.delete(chat) }, onDismiss = close)
    }
}

/** How the model behaves in this chat only: extra instructions, creativity, thinking effort; more in developer mode. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChatSettingsSheet(vm: AppViewModel, onDismiss: () -> Unit) {
    var settings by remember { mutableStateOf<ChatSettings?>(null) }
    LaunchedEffect(Unit) { settings = runCatching { vm.conversation.settings() }.getOrDefault(ChatSettings()) }
    val dev = LocalDevMode.current
    ModalBottomSheet(onDismissRequest = onDismiss) {
        val current = settings ?: return@ModalBottomSheet
        val set = { next: ChatSettings -> settings = next }
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 24.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Text("Chat settings", style = MaterialTheme.typography.titleLarge)
            Hint("These apply to this chat only, from the next reply on.")
            Field(current.systemPrompt, { set(current.copy(systemPrompt = it)) }, "Extra instructions", Icons.AutoMirrored.Outlined.Notes, lines = 3)
            Optional("Creativity", "Lower is more focused, higher is more inventive.", current.temperature, 0f..2f, 0.7) { set(current.copy(temperature = it)) }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Thinking effort", style = MaterialTheme.typography.titleSmall)
                Hint("How long a thinking model thinks before it answers.")
                val choices = listOf("" to "Default", "none" to "Off", "low" to "Low", "medium" to "Medium", "high" to "High")
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    choices.forEachIndexed { index, (value, label) ->
                        SegmentedButton(current.reasoningEffort == value, onClick = { set(current.copy(reasoningEffort = value)) }, shape = SegmentedButtonDefaults.itemShape(index, choices.size)) {
                            Text(label, maxLines = 1, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
            if (dev) {
                Optional("Top P", "Only the likeliest words that add up to this share are considered.", current.topP, 0.01f..1f, 0.9) { set(current.copy(topP = it)) }
                NumberField("Top K (empty for default)", current.topK) { set(current.copy(topK = it)) }
                NumberField("Context size in tokens (empty for the model's)", current.contextSize.takeIf { it > 0 }) { set(current.copy(contextSize = it ?: 0)) }
            }
            Button(onClick = { vm.conversation.saveSettings(current); onDismiss() }, modifier = Modifier.fillMaxWidth()) { Text("Save") }
        }
    }
}

/** A slider that can be left at the model's default with its switch. */
@Composable
private fun Optional(title: String, help: String, value: Double?, range: ClosedFloatingPointRange<Float>, start: Double, onChange: (Double?) -> Unit) =
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title + (value?.let { " · %.2f".format(it) } ?: " · default"), style = MaterialTheme.typography.titleSmall)
                Hint(help)
            }
            Switch(value != null, onCheckedChange = { onChange(if (it) start else null) })
        }
        if (value != null) Slider(value.toFloat(), onValueChange = { onChange(it.toDouble()) }, valueRange = range)
    }

@Composable
private fun NumberField(label: String, value: Int?, onChange: (Int?) -> Unit) = OutlinedTextField(
    value?.toString().orEmpty(), { text -> onChange(text.filter(Char::isDigit).toIntOrNull()) },
    label = { Text(label) },
    singleLine = true,
    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
    modifier = Modifier.fillMaxWidth(),
)
