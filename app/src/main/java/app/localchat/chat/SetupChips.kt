package app.localchat.chat

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Bookmark
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DriveFileRenameOutline
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.localchat.AppViewModel
import app.localchat.core.tr
import app.localchat.ui.AskText
import app.localchat.ui.Confirm

/**
 * The person's setups on a new chat: a tap starts from one. The picked one opens a menu: start without
 * it, use it for every new chat, rename or delete it. A new one is made from what the tools sheet shows
 * ([onNew]).
 */
@Composable
fun SetupChips(vm: AppViewModel, onNew: () -> Unit) {
    val conversation = vm.conversation
    var menu by remember { mutableStateOf(false) }
    var dialog by remember { mutableStateOf("") }
    val picked = vm.setups.all.firstOrNull { it.id == conversation.setup?.id }
    FlowRow(Modifier.padding(horizontal = 24.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
        vm.setups.all.forEach { setup ->
            val on = setup == picked
            Box {
                FilterChip(
                    selected = on,
                    onClick = { if (on) menu = true else conversation.use(setup) },
                    label = { Text(setup.name) },
                    leadingIcon = if (on) { { Icon(Icons.Filled.Check, null, Modifier.size(FilterChipDefaults.IconSize)) } } else null,
                    trailingIcon = if (on) { { Icon(Icons.Outlined.MoreVert, tr("Setup options"), Modifier.size(FilterChipDefaults.IconSize)) } } else null,
                )
                if (on) DropdownMenu(menu, onDismissRequest = { menu = false }) {
                    val usual = vm.setups.defaultId == setup.id
                    DropdownMenuItem({ Text(tr("Start without it")) }, { menu = false; conversation.use(Setup.NONE) }, leadingIcon = { Icon(Icons.Outlined.Bookmark, null) })
                    DropdownMenuItem(
                        { Text(if (usual) tr("Stop using it for every new chat") else tr("Use it for every new chat")) },
                        { menu = false; vm.feedback.attempt { vm.setups.makeDefault(setup.takeUnless { usual }) } },
                        leadingIcon = { Icon(if (usual) Icons.Outlined.Star else Icons.Outlined.StarOutline, null) },
                    )
                    DropdownMenuItem({ Text(tr("Rename")) }, { menu = false; dialog = "rename" }, leadingIcon = { Icon(Icons.Outlined.DriveFileRenameOutline, null) })
                    DropdownMenuItem({ Text(tr("Delete")) }, { menu = false; dialog = "delete" }, leadingIcon = { Icon(Icons.Outlined.Delete, null) })
                }
            }
        }
        AssistChip(onClick = onNew, label = { Text(tr("Setup")) }, leadingIcon = { Icon(Icons.Outlined.Add, null, Modifier.size(AssistChipDefaults.IconSize)) })
    }
    val close = { dialog = "" }
    if (picked != null) when (dialog) {
        "rename" -> AskText(tr("Rename setup"), tr("Name"), Icons.Outlined.DriveFileRenameOutline, initial = picked.name, action = tr("Rename"), onDismiss = close, onDone = { close(); vm.feedback.attempt { vm.setups.rename(picked, it) } })
        "delete" -> Confirm(tr("Delete “{}”?", picked.name), tr("Chats that started from it stay as they are."), tr("Delete"), onDismiss = close, onConfirm = {
            close()
            vm.feedback.attempt { vm.setups.delete(picked); conversation.use(Setup.NONE) }
        })
    }
}
