@file:OptIn(ExperimentalMaterial3Api::class)

package app.localchat.browser

import android.content.Intent
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.net.toUri
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.compose.LifecycleStartEffect
import app.localchat.core.tr
import app.localchat.ui.Hint
import app.localchat.ui.rememberCopy
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.mozilla.geckoview.GeckoSession.PromptDelegate
import org.mozilla.geckoview.GeckoView

/**
 * The page in front of [pages] with the browser's controls. [hold] takes the browser over from the model
 * or gives it back, [stop] ends the model's work, and [keep] answers whether an offered file is wanted.
 * [end] closes the browser, [onClose] only leaves its page.
 */
@Composable
fun LiveView(pages: Pages?, hold: (Boolean) -> Unit, stop: () -> Unit, keep: (Offer, Boolean) -> Unit, end: () -> Unit, onClose: () -> Unit) {
    if (pages == null) {
        LaunchedEffect(Unit) { onClose() } // the browser was closed meanwhile
        return
    }
    val tab = pages.current
    val watching = pages.workingSince != null && !pages.held
    var finding by remember(tab) { mutableStateOf(false) }

    /** What the person does with the browser itself takes it over from the model first. */
    fun own(action: () -> Unit) {
        if (watching) hold(true)
        action()
    }
    // While the model works, Back only leaves: going back in the page would take it away from under the model.
    BackHandler(enabled = tab.fullScreen || (tab.canGoBack && !watching)) { if (tab.fullScreen) tab.session.exitFullScreen() else tab.session.goBack(true) }
    WholeScreen(tab.fullScreen)
    Scaffold(
        Modifier.imePadding(),
        topBar = {
            if (!tab.fullScreen) Column {
                TopAppBar(
                    navigationIcon = { IconButton(onClick = onClose) { Icon(Icons.Outlined.Close, tr("Back to chat")) } },
                    title = {
                        AddressBar(tab) { typed -> own { tab.go(typed) } }
                    },
                    actions = {
                        PagesButton(pages, ::own)
                        PageMenu(tab, onFind = { finding = true }, end)
                    },
                )
                if (tab.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (finding) FindBar(tab) { finding = false }
            }
        },
        bottomBar = { if (!tab.fullScreen) Strip(pages, hold, stop) },
    ) { padding -> key(tab) { WebPage(tab, Modifier.padding(padding).fillMaxSize()) } }
    tab.prompts.open?.let { PromptDialog(it) }
    pages.offer?.takeIf { !it.answered }?.let { OfferDialog(it, keep) }
}

/** A file a page offers. The chat asks the same; the first answer counts. */
@Composable
private fun OfferDialog(offer: Offer, keep: (Offer, Boolean) -> Unit) = AlertDialog(
    onDismissRequest = { keep(offer, false) },
    title = { Text(tr("Save this file?")) },
    text = { Text(offer.name + "\n\n" + tr("From {}. It goes into the folder “Browser” on your server, and the assistant can read it. Nothing is kept on this phone.", offer.host)) },
    confirmButton = { TextButton(onClick = { keep(offer, true) }) { Text(tr("Save")) } },
    dismissButton = { TextButton(onClick = { keep(offer, false) }) { Text(tr("Don't save")) } },
)

/** How many pages are open; a tap lists them. */
@Composable
private fun PagesButton(pages: Pages, own: (() -> Unit) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val count = tr("{} pages open", pages.all.size)
    IconButton(onClick = { open = true }) {
        Text(
            pages.all.size.toString(), style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.border(2.dp, LocalContentColor.current, RoundedCornerShape(6.dp)).padding(horizontal = 7.dp, vertical = 2.dp).clearAndSetSemantics { contentDescription = count },
        )
    }
    if (open) ModalBottomSheet(onDismissRequest = { open = false }) {
        Column(Modifier.navigationBarsPadding().padding(start = 20.dp, end = 12.dp, bottom = 16.dp)) {
            Text(tr("Pages in this chat"), style = MaterialTheme.typography.titleLarge)
            pages.all.forEach { page ->
                val host = page.address.toUri().host.orEmpty().removePrefix("www.")
                Row(
                    Modifier.fillMaxWidth().clickable { own { pages.show(page) }; open = false }.heightIn(min = 56.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(page.title.ifBlank { host.ifBlank { tr("Empty page") } }, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                        Text(if (page === pages.current) tr("In front") + " · $host" else host, maxLines = 1, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = { own { pages.close(page) } }) { Icon(Icons.Outlined.Close, tr("Close this page")) }
                }
            }
            TextButton(onClick = { own { pages.open() }; open = false }, enabled = pages.all.size < Pages.MOST) { Text(tr("New page")) }
            Hint(tr("Up to {} pages can be open. They all close, and are forgotten, with the browser.", Pages.MOST))
        }
    }
}

/** Looks for words on the page of [tab]; the keyboard's search key goes on to the next place. */
@Composable
private fun FindBar(tab: Tab, onClose: () -> Unit) {
    var words by remember { mutableStateOf("") }
    var found by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    fun find() {
        scope.launch { found = runCatching { tab.session.finder.find(words.ifEmpty { null }, 0).await() }.getOrNull()?.let { if (it.found) "${it.current}/${it.total}" else "0/0" } }
    }
    DisposableEffect(tab) { onDispose { tab.session.finder.clear() } }
    BackHandler(onBack = onClose)
    OutlinedTextField(
        words, { words = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), singleLine = true,
        placeholder = { Text(tr("Find on this page")) },
        suffix = found?.let { { Text(it) } },
        trailingIcon = { IconButton(onClick = onClose) { Icon(Icons.Outlined.Close, tr("Close")) } },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { find() }),
    )
}

/** The page itself. Out of sight it is drawn off screen, so that the model can go on. */
@Composable
private fun WebPage(tab: Tab, modifier: Modifier) {
    val context = LocalContext.current
    val view = remember { GeckoView(context) }
    LifecycleStartEffect(tab) {
        tab.show(view)
        // Android's file picker covers this screen while the page still waits for the file.
        onStopOrDispose { if (tab.prompts.open?.prompt !is PromptDelegate.FilePrompt) tab.hide(view) }
    }
    AndroidView(factory = { view }, onRelease = tab::hide, modifier = modifier)
}

/** Hides Android's own bars while a page, such as a video, wants the whole screen. */
@Composable
private fun WholeScreen(on: Boolean) {
    val window = LocalActivity.current?.window ?: return
    DisposableEffect(on) {
        val bars = WindowCompat.getInsetsController(window, window.decorView)
        if (on) bars.hide(WindowInsetsCompat.Type.systemBars())
        onDispose { bars.show(WindowInsetsCompat.Type.systemBars()) }
    }
}

/** Which site this is; a tap turns it into a field for another address or a search. */
@Composable
private fun AddressBar(tab: Tab, onGo: (String) -> Unit) {
    var editing by remember { mutableStateOf(false) }
    Surface(onClick = { editing = true }, enabled = !editing, shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (editing) {
                BackHandler { editing = false }
                AddressField(tab.address, Modifier.weight(1f)) { typed ->
                    editing = false
                    if (typed.isNotBlank()) onGo(typed)
                }
                IconButton(onClick = { editing = false }) { Icon(Icons.Outlined.Close, tr("Cancel")) }
            } else {
                val safe = tab.address.startsWith("https:")
                if (tab.address.isNotEmpty()) Icon(if (safe) Icons.Outlined.Lock else Icons.Outlined.LockOpen, if (safe) tr("Secure connection") else tr("Connection isn't secure"), Modifier.size(16.dp))
                Text(tab.address.toUri().host.orEmpty().removePrefix("www.").ifBlank { tr("Search or type an address") }, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
                if (tab.loading) IconButton(onClick = tab.session::stop) { Icon(Icons.Outlined.Close, tr("Stop loading")) }
                else if (tab.address.isNotEmpty()) IconButton(onClick = tab::reload) { Icon(Icons.Outlined.Refresh, tr("Load again")) }
            }
        }
    }
}

@Composable
private fun AddressField(address: String, modifier: Modifier, onGo: (String) -> Unit) {
    var text by remember { mutableStateOf(TextFieldValue(address, TextRange(0, address.length))) }
    val focus = remember { FocusRequester() }
    BasicTextField(
        text, { text = it }, modifier.focusRequester(focus), singleLine = true,
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
        keyboardActions = KeyboardActions(onGo = { onGo(text.text) }),
    )
    LaunchedEffect(Unit) { focus.requestFocus() }
}

@Composable
private fun PageMenu(tab: Tab, onFind: () -> Unit, end: () -> Unit) = Box {
    var open by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val copy = rememberCopy()

    @Composable
    fun item(label: String, enabled: Boolean, action: () -> Unit) = DropdownMenuItem(text = { Text(label) }, enabled = enabled, onClick = { open = false; action() })
    IconButton(onClick = { open = true }) { Icon(Icons.Outlined.MoreVert, tr("More")) }
    DropdownMenu(open, onDismissRequest = { open = false }) {
        item(tr("Back"), tab.canGoBack) { tab.session.goBack(true) }
        item(tr("Forward"), tab.canGoForward) { tab.session.goForward(true) }
        item(tr("Find on this page"), tab.address.isNotEmpty(), onFind)
        item(tr("Copy address"), tab.address.isNotEmpty()) { copy(tab.address) }
        item(tr("Open in your own browser"), tab.address.isNotEmpty()) { val _ = runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, tab.address.toUri())) } }
        HorizontalDivider()
        item(tr("Close the browser"), true, end)
    }
}

/** What the assistant is doing, with the ways to step in. */
@Composable
private fun Strip(pages: Pages, hold: (Boolean) -> Unit, stop: () -> Unit) = Surface(
    color = MaterialTheme.colorScheme.secondaryContainer,
    shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
) {
    val since = pages.workingSince
    Row(
        Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(Modifier.weight(1f)) {
            val (title, detail) = when {
                since == null -> tr("Waiting for the assistant") to tr("You can use the page yourself, for example to sign in.")
                pages.held -> tr("You have the page") to tr("The assistant waits until you give it back.")
                else -> pages.step.ifBlank { tr("Thinking") } to tr("Step {}, {} seconds so far", pages.steps, secondsSince(since))
            }
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(detail, style = MaterialTheme.typography.bodySmall)
        }
        if (since != null) {
            if (pages.held) Button(onClick = { hold(false) }) { Text(tr("Give back")) } else TextButton(onClick = { hold(true) }) { Text(tr("Take over")) }
            TextButton(onClick = stop) { Text(tr("Stop")) }
        }
    }
}

/** The seconds since [start] on the phone's running clock, counting on. */
@Composable
private fun secondsSince(start: Long): Long {
    var now by remember(start) { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(start) {
        while (true) {
            delay(1_000)
            now = SystemClock.elapsedRealtime()
        }
    }
    return (now - start) / 1_000
}
