package app.localchat.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.localchat.ChatViewModel
import app.localchat.R

/** Side panel: start a chat, reopen or delete a past one, open settings. */
@Composable
fun ChatDrawer(vm: ChatViewModel, onClose: () -> Unit, onOpenSettings: () -> Unit) =
    ModalDrawerSheet(drawerContainerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.padding(12.dp)) {
            NavigationDrawerItem(
                label = { Text("New chat") },
                icon = { Icon(painterResource(R.drawable.ic_add), null) },
                selected = false,
                onClick = { vm.newChat(); onClose() },
            )
            Text(
                "Recents",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 8.dp),
            )
        }
        LazyColumn(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            items(vm.conversations, key = { it.id }) { conversation ->
                NavigationDrawerItem(
                    label = { Text(conversation.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    selected = conversation.id == vm.current.id,
                    onClick = { vm.open(conversation); onClose() },
                    badge = {
                        IconButton(onClick = { vm.delete(conversation) }) {
                            Icon(painterResource(R.drawable.ic_delete), "Delete chat")
                        }
                    },
                )
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outline)
        NavigationDrawerItem(
            label = { Text("Server settings") },
            icon = { Icon(painterResource(R.drawable.ic_settings), null) },
            selected = false,
            onClick = { onClose(); onOpenSettings() },
            modifier = Modifier.padding(12.dp),
        )
    }
