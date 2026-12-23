package app.localchat.chat

import android.content.Intent
import android.text.format.Formatter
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
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.localchat.AppViewModel
import app.localchat.browser.BrowserActivity
import app.localchat.browser.BrowserAsk
import app.localchat.browser.Engine
import app.localchat.browser.FileAsk
import app.localchat.browser.LocalChats
import app.localchat.browser.PhoneAsk
import app.localchat.core.tr
import app.localchat.inbox.rememberNotifications
import app.localchat.phone.PhoneAskCard
import app.localchat.projects.chats
import app.localchat.ui.Dot
import app.localchat.ui.Hint
import app.localchat.ui.toggle

/** Whether the open chat can be given the browser now: it doesn't have it yet, and no reply is being written. */
val AppViewModel.canBrowse get() = conversation.current?.id !in local.browsing && !conversation.busy && session.config.model.isNotBlank()

/** The globe of a new chat, which starts it with the browser. A chat that has begun offers that in its ⋮ menu. */
@Composable
fun BrowserButton(vm: AppViewModel) {
    var asking by remember { mutableStateOf(false) }
    IconButton(onClick = { asking = true }, enabled = vm.canBrowse) { Icon(Icons.Outlined.Language, tr("Use the browser in this chat")) }
    if (asking) AskBrowser(vm) { asking = false }
}

/** Asks before the open chat may use the browser, and says so when it is already used in as many chats as it can. */
@Composable
fun AskBrowser(vm: AppViewModel, close: () -> Unit) {
    val begin: () -> Unit = { close(); vm.startBrowser() }
    val notify = rememberNotifications(begin)
    if (vm.local.browsing.size >= Engine.MAX_TABS) {
        val names = vm.chatList.chats.filter { it.id in vm.local.browsing }.joinToString { "“${it.title.ifBlank { tr("New chat") }}”" }
        AlertDialog(
            onDismissRequest = close,
            icon = { Icon(Icons.Outlined.Language, null) },
            title = { Text(tr("The browser is busy")) },
            text = { Text(tr("It is already open in {} chats: {}. Close the browser in one of them first, then try again here.", Engine.MAX_TABS, names)) },
            confirmButton = { TextButton(onClick = close) { Text(tr("OK")) } },
        )
    } else {
        AlertDialog(
            onDismissRequest = close,
            icon = { Icon(Icons.Outlined.Language, null) },
            title = { Text(tr("Let the assistant use a browser in this chat?")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(tr("It can open websites and click, type and scroll on them for you, in a private browser on this phone."))
                    Text(tr("A bubble stays above the message box while it's on. Tap it to watch, or to step in yourself."))
                    Text(tr("It asks you before it opens an address on your home network or sends a form."))
                    Text(tr("Only this chat gets the browser. Close it when you're done: the conversation is saved, and the pages and sign-ins are forgotten."))
                }
            },
            confirmButton = { TextButton(onClick = { if (vm.session.background) notify() else begin() }) { Text(tr("Allow in this chat")) } },
            dismissButton = { TextButton(onClick = close) { Text(tr("Not now")) } },
        )
    }
}

/** The bubble that stays above the message box while this chat's browser is open: tap to watch, × to close it. */
@Composable
fun BrowserBubble(vm: AppViewModel) {
    val chat = vm.conversation.current?.takeIf { it.id in vm.local.browsing } ?: return
    val context = LocalContext.current
    val step = vm.local.step(chat.id)
    Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
        Surface(
            onClick = { context.startActivity(Intent(context, BrowserActivity::class.java).putExtra(BrowserActivity.CHAT, vm.local.tab(chat.id))) },
            shape = RoundedCornerShape(50),
            color = MaterialTheme.colorScheme.primaryContainer,
            shadowElevation = 3.dp,
        ) {
            Row(Modifier.padding(start = 14.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Dot(MaterialTheme.colorScheme.primary, pulsing = step != null, size = 10.dp)
                Column(Modifier.padding(vertical = 8.dp)) {
                    Text(step?.let { "$it…" } ?: tr("Browser open"), style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(if (step != null) tr("Tap to watch") else tr("Tap to see the page"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.7f))
                }
                IconButton(onClick = vm::closeBrowser) { Icon(Icons.Outlined.Close, tr("Close the browser")) }
            }
        }
    }
}

/** What a turn here may only do when the person says so, with their answer; nothing when it waits for nothing. */
@Composable
fun LocalAskCard(chat: String, local: LocalChats) = when (val ask = local.ask(chat)) {
    is BrowserAsk -> BrowserAskCard(chat, local, ask)
    is FileAsk -> FileAskCard(ask)
    is PhoneAsk -> PhoneAskCard(ask)
    null -> Unit
}

@Composable
private fun FileAskCard(ask: FileAsk) = AskFrame(tr("Save this file?")) {
    val size = ask.size.takeIf { it > 0 }?.let { Formatter.formatShortFileSize(LocalContext.current, it) }
    Text(listOfNotNull(ask.name, size).joinToString(", "), style = MaterialTheme.typography.titleSmall)
    Hint(tr("From {}. It goes into the folder “Browser” on your server, and the assistant can read it. Nothing is kept on this phone.", ask.host))
    YesNo(tr("Save"), tr("Don't save")) { ask.answer.complete(it) }
}

@Composable
private fun BrowserAskCard(chat: String, browser: LocalChats, ask: BrowserAsk) {
    val form = ask.form
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        AskFrame(if (form == null) tr("Open a page on your home network?") else tr("Send this form?")) {
            if (form == null) {
                Text(tr("The assistant wants to open {}. Pages there can control your devices.", ask.host), style = MaterialTheme.typography.bodyMedium)
                Hint(tr("Allowing it covers this address until the browser closes."))
            } else {
                Text(tr("To {}", ask.host), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (form.isNotEmpty()) Text(form, style = MaterialTheme.typography.bodyMedium)
            }
            YesNo(if (form == null) tr("Open") else tr("Send"), if (form == null) tr("Don't open") else tr("Don't send")) { ask.answer.complete(it) }
        }
        if (form != null) {
            val on = browser.asksForForms(chat)
            Row(Modifier.toggle(on) { browser.askForForms(chat, it) }.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(tr("Ask before sending forms"), style = MaterialTheme.typography.bodyMedium)
                    Hint(tr("Searches are sent without asking. Turning this off lasts until the browser closes."))
                }
                Switch(on, onCheckedChange = null)
            }
        }
    }
}
