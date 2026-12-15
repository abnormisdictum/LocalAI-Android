package app.localchat.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationDrawerItemDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.localchat.ChatViewModel

/** Side panel: a new chat, the other places of the app, recent chats, and Settings. */
@Composable
fun ChatDrawer(vm: ChatViewModel, onClose: () -> Unit, onOpen: (String) -> Unit) =
    ModalDrawerSheet(drawerContainerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
        Text(
            "LocalAI",
            style = MaterialTheme.typography.headlineSmall,
            fontFamily = FontFamily.Serif,
            modifier = Modifier.padding(start = 28.dp, top = 24.dp, bottom = 12.dp),
        )
        LazyColumn(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            item {
                NavigationDrawerItem(
                    label = { Text("New chat") },
                    icon = { Icon(Icons.Outlined.EditNote, null) },
                    selected = vm.current == null,
                    onClick = { vm.newChat(); onClose() },
                    colors = NavigationDrawerItemDefaults.colors(unselectedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                )
            }
            if (Screens.dock.any { it.screen in listOf(Screens.AGENTS, Screens.KNOWLEDGE, Screens.MODELS) && vm.access.shows(it.screen) }) header("Your server")
            items(Screens.dock.filter { it.screen != Screens.CHAT && it.screen != Screens.SETTINGS && vm.access.shows(it.screen) }) { place ->
                NavigationDrawerItem(
                    label = { Text(place.label) },
                    icon = { Icon(place.icon, null) },
                    selected = false,
                    onClick = { onClose(); onOpen(place.screen) },
                )
            }
            header("Recents")
            items(vm.chats, key = { it.id }) { chat ->
                NavigationDrawerItem(
                    label = { Text(chat.title.ifBlank { "Untitled" }, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    icon = { Icon(Icons.AutoMirrored.Outlined.Chat, null) },
                    selected = chat.id == vm.current?.id,
                    onClick = { vm.open(chat); onClose() },
                    badge = { DeleteButton(chat.title.ifBlank { "this chat" }) { vm.delete(chat) } },
                )
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        NavigationDrawerItem(
            label = { Text("Settings") },
            icon = { Icon(Icons.Outlined.Settings, null) },
            selected = false,
            onClick = { onClose(); onOpen(Screens.SETTINGS) },
            modifier = Modifier.padding(12.dp),
        )
    }

private fun LazyListScope.header(text: String) = item {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, top = 20.dp, bottom = 8.dp),
    )
}
