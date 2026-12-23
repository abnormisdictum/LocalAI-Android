@file:OptIn(ExperimentalMaterial3Api::class)

package app.localchat.browser

import android.content.Intent
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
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
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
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
import app.localchat.ui.rememberCopy
import kotlinx.coroutines.delay
import org.mozilla.geckoview.GeckoSession.PromptDelegate
import org.mozilla.geckoview.GeckoView

/** The page of [tab] with the browser's controls; [hold] takes it over from the model or gives it back, [stop] ends the model's work. */
@Composable
fun LiveView(tab: Tab?, hold: (Boolean) -> Unit, stop: () -> Unit, onClose: () -> Unit) {
    if (tab == null) {
        LaunchedEffect(Unit) { onClose() } // the browser was closed meanwhile
        return
    }
    val watching = tab.workingSince != null && !tab.held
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
                        AddressBar(tab) { typed ->
                            if (watching) hold(true)
                            tab.go(typed)
                        }
                    },
                    actions = { PageMenu(tab) },
                )
                if (tab.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        },
        bottomBar = { if (!tab.fullScreen) Strip(tab, hold, stop) },
    ) { padding -> WebPage(tab, Modifier.padding(padding).fillMaxSize()) }
    tab.prompts.open?.let { PromptDialog(it) }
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
private fun PageMenu(tab: Tab) = Box {
    var open by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val copy = rememberCopy()

    @Composable
    fun item(label: String, enabled: Boolean, action: () -> Unit) = DropdownMenuItem(text = { Text(label) }, enabled = enabled, onClick = { open = false; action() })
    IconButton(onClick = { open = true }) { Icon(Icons.Outlined.MoreVert, tr("More")) }
    DropdownMenu(open, onDismissRequest = { open = false }) {
        item(tr("Back"), tab.canGoBack) { tab.session.goBack(true) }
        item(tr("Forward"), tab.canGoForward) { tab.session.goForward(true) }
        item(tr("Copy address"), tab.address.isNotEmpty()) { copy(tab.address) }
        item(tr("Open in your own browser"), tab.address.isNotEmpty()) { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, tab.address.toUri())) } }
    }
}

/** What the assistant is doing, with the ways to step in. */
@Composable
private fun Strip(tab: Tab, hold: (Boolean) -> Unit, stop: () -> Unit) = Surface(
    color = MaterialTheme.colorScheme.secondaryContainer,
    shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
) {
    val since = tab.workingSince
    Row(
        Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(Modifier.weight(1f)) {
            val (title, detail) = when {
                since == null -> tr("Waiting for the assistant") to tr("You can use the page yourself, for example to sign in.")
                tab.held -> tr("You have the page") to tr("The assistant waits until you give it back.")
                else -> tab.step.ifBlank { tr("Thinking") } to tr("Step {}, {} seconds so far", tab.steps, secondsSince(since))
            }
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(detail, style = MaterialTheme.typography.bodySmall)
        }
        if (since != null) {
            if (tab.held) Button(onClick = { hold(false) }) { Text(tr("Give back")) } else TextButton(onClick = { hold(true) }) { Text(tr("Take over")) }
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
