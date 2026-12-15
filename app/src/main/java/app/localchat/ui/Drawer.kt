package app.localchat.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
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

/** Side panel: chats, the server's sections, and the connection settings. */
@Composable
fun ChatDrawer(vm: ChatViewModel, onClose: () -> Unit, onOpen: (String) -> Unit) =
    ModalDrawerSheet(drawerContainerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
        LazyColumn(Modifier.weight(1f).padding(12.dp)) {
            item {
                NavigationDrawerItem(
                    label = { Text("New chat") },
                    icon = { Icon(painterResource(R.drawable.ic_add), null) },
                    selected = false,
                    onClick = { vm.newChat(); onClose() },
                )
            }
            header("Server")
            items(Screens.sections) { section ->
                NavigationDrawerItem(label = { Text(section) }, selected = false, onClick = { onClose(); onOpen(section) })
            }
            header("Recents")
            items(vm.chats, key = { it.id }) { chat ->
                NavigationDrawerItem(
                    label = { Text(chat.title.ifBlank { "Untitled" }, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    selected = chat.id == vm.current?.id,
                    onClick = { vm.open(chat); onClose() },
                    badge = {
                        IconButton(onClick = { vm.delete(chat) }) {
                            Icon(painterResource(R.drawable.ic_delete), "Delete chat")
                        }
                    },
                )
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outline)
        NavigationDrawerItem(
            label = { Text("Connection") },
            icon = { Icon(painterResource(R.drawable.ic_settings), null) },
            selected = false,
            onClick = { onClose(); onOpen(Screens.CONNECTION) },
            modifier = Modifier.padding(12.dp),
        )
    }

private fun LazyListScope.header(text: String) = item {
    Text(
        text,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 8.dp),
    )
}
