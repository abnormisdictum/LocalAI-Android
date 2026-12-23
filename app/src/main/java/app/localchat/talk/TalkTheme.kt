package app.localchat.talk

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import app.localchat.core.Branding
import app.localchat.core.Http
import app.localchat.core.branding
import app.localchat.ui.AppTheme

/** The Talk assistant's screens in the app's look, with the accent of Talk's own server; LocalAI's while it loads. */
@Composable
fun TalkTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val connection = remember { TalkStore.of(context).load().connection }
    val branding by produceState(Branding(), connection) { if (connection.baseUrl.isNotBlank()) value = Http(connection).branding() ?: Branding() }
    AppTheme(branding.accentLight, branding.accentDark, content = content)
}
