package app.localchat.talk

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import app.localchat.core.Branding
import app.localchat.core.Http
import app.localchat.core.ServerConfig
import app.localchat.core.branding
import app.localchat.ui.AppTheme

/** The Talk assistant's screens in the app's look, with the accent of the [server] it talks to (Talk's own unless given); LocalAI's while it loads. */
@Composable
fun TalkTheme(server: ServerConfig? = null, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val connection = remember { server ?: TalkStore.of(context).load().connection }
    val branding by produceState(Branding(), connection) { if (connection.baseUrl.isNotBlank()) value = Http(connection).branding() ?: Branding() }
    AppTheme(branding.accentLight, branding.accentDark, content = content)
}
