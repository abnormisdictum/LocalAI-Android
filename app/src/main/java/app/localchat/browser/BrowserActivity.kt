package app.localchat.browser

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.net.toUri
import app.localchat.core.tr
import app.localchat.ui.AppTheme
import org.mozilla.geckoview.GeckoView

/** The live view: the chat's browser page as the model works in it. The person can tap and type here too. */
class BrowserActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val chat = intent.getStringExtra(CHAT).orEmpty()
        setContent { AppTheme { LiveView(Engine.tabs[chat], onBack = ::finish) } }
    }

    companion object {
        /** Extra: the tab to show (LocalChats.tab: named after the chat it opened in, and kept when the chat is saved under a new id). */
        const val CHAT = "chat"
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LiveView(tab: Tab?, onBack: () -> Unit) {
    if (tab == null) {
        LaunchedEffect(Unit) { onBack() } // the browser was closed meanwhile
        return
    }
    Scaffold(
        topBar = {
            Column {
                TopAppBar(
                    navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, tr("Back to chat")) } },
                    title = {
                        Column {
                            Text(tab.title.ifBlank { tr("Browser") }, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                Icon(Icons.Outlined.Lock, null, Modifier.size(12.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(
                                    tab.address.toUri().host.orEmpty().removePrefix("www.").ifBlank { tr("Private page") },
                                    maxLines = 1,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    },
                )
                if (tab.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        },
        bottomBar = { Step(tab.step) },
    ) { padding ->
        AndroidView(
            factory = { context -> GeckoView(context).also(tab::show) },
            onRelease = tab::hide,
            modifier = Modifier.padding(padding).fillMaxSize(),
        )
    }
}

/** What the assistant did last, and a reminder that the person may step in. */
@Composable
private fun Step(step: String) = Surface(
    color = MaterialTheme.colorScheme.secondaryContainer,
    shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
) {
    Row(
        Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(Icons.Outlined.TouchApp, null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
        Column {
            Text(step.ifBlank { tr("Waiting for the assistant") }, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSecondaryContainer)
            Text(tr("Green outlines show what it clicks. You can tap and type here too, for example to sign in."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSecondaryContainer)
        }
    }
}
