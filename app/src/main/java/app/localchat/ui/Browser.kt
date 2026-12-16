package app.localchat.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.localchat.AppViewModel
import app.localchat.browser.BrowserActivity
import app.localchat.browser.Engine

/** The top-bar globe: asks before this chat may use the browser. Shown only while the browser is off here. */
@Composable
fun BrowserButton(vm: AppViewModel) {
    if (vm.conversation.current?.id in vm.browser.open) return
    var asking by remember { mutableStateOf(false) }
    IconButton(onClick = { asking = true }, enabled = !vm.conversation.busy && vm.session.config.model.isNotBlank()) { Icon(Icons.Outlined.Language, "Use the browser in this chat") }
    if (!asking) return
    val close = { asking = false }
    if (vm.browser.open.size >= Engine.MAX_TABS) {
        val names = vm.chatList.chats.filter { it.id in vm.browser.open }.joinToString { "“${it.title.ifBlank { "New chat" }}”" }
        AlertDialog(
            onDismissRequest = close,
            icon = { Icon(Icons.Outlined.Language, null) },
            title = { Text("The browser is busy") },
            text = { Text("It is already open in ${Engine.MAX_TABS} chats: $names. Close the browser in one of them first, then try again here.") },
            confirmButton = { TextButton(onClick = close) { Text("OK") } },
        )
    } else {
        AlertDialog(
            onDismissRequest = close,
            icon = { Icon(Icons.Outlined.Language, null) },
            title = { Text("Let the assistant use a browser in this chat?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("It can open websites and click, type and scroll on them for you, in a private browser on this phone.")
                    Text("A bubble stays above the message box while it's on. Tap it to watch, or to step in yourself.")
                    Text("Only this chat gets the browser. Close it when you're done: the conversation is saved, and the pages and sign-ins are forgotten.")
                }
            },
            confirmButton = { TextButton(onClick = { close(); vm.startBrowser() }) { Text("Allow in this chat") } },
            dismissButton = { TextButton(onClick = close) { Text("Not now") } },
        )
    }
}

/** The bubble that stays above the message box while this chat's browser is open: tap to watch, × to close it. */
@Composable
fun BrowserBubble(vm: AppViewModel) {
    val chat = vm.conversation.current?.takeIf { it.id in vm.browser.open } ?: return
    val context = LocalContext.current
    val step = vm.browser.step(chat.id)
    Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
        Surface(
            onClick = { context.startActivity(Intent(context, BrowserActivity::class.java).putExtra(BrowserActivity.CHAT, vm.browser.tab(chat.id))) },
            shape = RoundedCornerShape(50),
            color = MaterialTheme.colorScheme.primaryContainer,
            shadowElevation = 3.dp,
        ) {
            Row(Modifier.padding(start = 14.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Dot(MaterialTheme.colorScheme.primary, pulsing = step != null, size = 10.dp)
                Column(Modifier.padding(vertical = 8.dp)) {
                    Text(step?.let { "$it…" } ?: "Browser open", style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(if (step != null) "Tap to watch" else "Tap to see the page", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.7f))
                }
                IconButton(onClick = vm::closeBrowser) { Icon(Icons.Outlined.Close, "Close the browser") }
            }
        }
    }
}
