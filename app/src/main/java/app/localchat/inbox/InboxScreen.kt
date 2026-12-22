package app.localchat.inbox

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.DoneAll
import androidx.compose.material.icons.outlined.Downloading
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material.icons.outlined.MarkEmailRead
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.PriorityHigh
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.localchat.AppViewModel
import app.localchat.chat.AskCard
import app.localchat.chat.period
import app.localchat.core.Page
import app.localchat.core.Place
import app.localchat.core.tr
import app.localchat.core.webPage
import app.localchat.files.what
import app.localchat.projects.ago
import app.localchat.ui.Badge
import app.localchat.ui.Confirm
import app.localchat.ui.EmptyState
import app.localchat.ui.ErrorBanner
import app.localchat.ui.Hint
import app.localchat.ui.ListHeader
import app.localchat.ui.ListPadding
import app.localchat.ui.Panel
import app.localchat.ui.Section
import app.localchat.ui.isShown
import app.localchat.ui.rememberRemote
import java.time.LocalDate

/** The filters over the inbox, and the news each one keeps. */
private enum class Kept(private val words: String, val keeps: (News) -> Boolean) {
    ALL("All", { true }),
    NEEDS_YOU("Needs you", News::waiting),
    AUTOMATIONS("Automations", News::automated),
    RUNNING("Running", { it.progress != null });

    val label get() = tr(words)
}

/**
 * The server's inbox (mockup A2): what waits for the person first, with its answers, then the news by
 * day. Tapped, an item opens its chat here, or its page on LocalAI's web interface when the app has none.
 */
@Composable
fun InboxScreen(vm: AppViewModel, dock: @Composable () -> Unit, go: (Page) -> Unit, onBack: () -> Unit) {
    val inbox = vm.inbox
    val mail = inbox.mail
    val remote = rememberRemote { inbox.load() }
    val browser = LocalUriHandler.current
    var kept by rememberSaveable { mutableStateOf(Kept.ALL) }
    var clearing by remember { mutableStateOf(false) }
    val http = vm.session.http
    val news = mail.news.filter(kept.keeps)
    val asks = if (kept == Kept.ALL || kept == Kept.NEEDS_YOU) mail.asks else emptyList()
    val today = LocalDate.now()
    Section(tr("Inbox"), onBack = onBack, remote = remote, dock = dock, actions = {
        if (mail.news.any { !it.read }) IconButton(onClick = { inbox.readAll() }) { Icon(Icons.Outlined.DoneAll, tr("Mark all read")) }
        if (mail.news.any(News::read)) IconButton(onClick = { clearing = true }) { Icon(Icons.Outlined.DeleteSweep, tr("Delete what is read")) }
    }) {
        vm.feedback.error?.let { ErrorBanner(it) }
        LazyColumn(contentPadding = ListPadding, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            item {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Kept.entries.forEach { FilterChip(selected = kept == it, onClick = { kept = it }, label = { Text(if (it == Kept.NEEDS_YOU && mail.waiting > 0) "${it.label} ${mail.waiting}" else it.label) }) }
                }
            }
            if (asks.isNotEmpty() || news.any(News::waiting)) item { ListHeader(tr("Needs you")) }
            items(asks, key = Ask::id) { ask ->
                Box(Modifier.padding(vertical = 4.dp)) {
                    AskCard(
                        ask, if (ask.chat.isEmpty()) http.webPage("/app/automations").orEmpty() else http.webPage(Page(Place.CHAT, ask.chat).web.orEmpty()).orEmpty(),
                        onYes = { inbox.answer(ask, yes = true) }, onNo = { inbox.answer(ask, yes = false) }, onReply = {},
                        onChat = { vm.openChat(ask.chat) }.takeIf { ask.chat.isNotEmpty() },
                    )
                }
            }
            val row: (News) -> Unit = { item ->
                if (!item.read) inbox.read(item)
                val page = item.page
                when {
                    item.chat != null -> vm.openChat(item.chat!!)
                    page?.isShown(vm.session.access) == true -> go(page)
                    else -> http.webPage(item.link)?.let(browser::openUri)
                }
            }
            items(news.filter(News::waiting), key = News::id) { NewsItem(it, { row(it) }, { inbox.read(it) }, { inbox.delete(it) }) }
            news.filterNot(News::waiting).groupBy { period(it.at, today) }.forEach { (day, items) ->
                item(key = day) { ListHeader(day) }
                items(items, key = News::id) { NewsItem(it, { row(it) }, { inbox.read(it) }, { inbox.delete(it) }) }
            }
            if (remote.data != null && asks.isEmpty() && news.isEmpty()) item {
                Box(Modifier.fillMaxWidth().padding(vertical = 48.dp)) {
                    EmptyState(Icons.Outlined.Inbox, if (kept == Kept.ALL) tr("Nothing here yet. Finished automations, requests for your approval and updates from your server land here.") else tr("Nothing of this kind."))
                }
            }
            if (!vm.alerts.on) item { OnYourPhone(vm) }
        }
    }
    if (clearing) Confirm(
        tr("Delete what is read?"), tr("Everything you have read goes from your server's inbox, also in the web interface. Unread items stay."), tr("Delete"),
        onConfirm = { clearing = false; inbox.deleteRead() }, onDismiss = { clearing = false },
    )
}

/** One item of the inbox: bold and marked "New" until it is read, with a bar while an update runs. */
@Composable
private fun NewsItem(news: News, onOpen: () -> Unit, onRead: () -> Unit, onDelete: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    ListItem(
        leadingContent = {
            Badge(
                when {
                    news.progress != null -> Icons.Outlined.Downloading
                    news.failed -> Icons.Outlined.ErrorOutline
                    news.needsYou -> Icons.Outlined.PriorityHigh
                    news.automated -> Icons.Outlined.Bolt
                    news.chat != null -> Icons.AutoMirrored.Outlined.Chat
                    else -> Icons.Outlined.Notifications
                },
            )
        },
        overlineContent = { Text(listOfNotNull(tr("New").takeIf { !news.read }, ago(news.at).takeIf(String::isNotEmpty)).joinToString(" · "), color = if (news.read) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary) },
        supportingContent = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (news.body.isNotBlank()) Text(news.body, maxLines = 3, overflow = TextOverflow.Ellipsis)
                news.progress?.let { LinearProgressIndicator({ it / 100f }, Modifier.fillMaxWidth().padding(top = 4.dp)) }
            }
        },
        trailingContent = {
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, tr("Options for {}", news.title)) }
                DropdownMenu(menu, onDismissRequest = { menu = false }) {
                    if (!news.read) DropdownMenuItem({ Text(tr("Mark read")) }, onClick = { menu = false; onRead() }, leadingIcon = { Icon(Icons.Outlined.MarkEmailRead, null) })
                    DropdownMenuItem({ Text(tr("Delete")) }, onClick = { menu = false; onDelete() }, leadingIcon = { Icon(Icons.Outlined.Delete, null) })
                }
            }
        },
        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = Modifier.padding(vertical = 3.dp).clip(MaterialTheme.shapes.large).clickable(onClick = onOpen),
    ) { Text(news.title, fontWeight = if (news.read) FontWeight.Normal else FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis) }
}

/** Offers the phone's notifications to a person who has them off. */
@Composable
private fun OnYourPhone(vm: AppViewModel) {
    val switch = rememberAlertSwitch(vm.alerts)
    Column(Modifier.padding(top = 16.dp)) {
        Panel(tr("Get these on your phone"), Icons.Outlined.Notifications, tr("See news and finished replies while the app is closed.")) {
            Hint(ALERTS_COST)
            if (switch.refused) BlockedByAndroid()
            TextButton(onClick = { switch.set(true) }) { Text(tr("Turn on notifications")) }
        }
    }
}
