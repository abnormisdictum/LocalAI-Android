package app.localchat

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import app.localchat.ui.App
import app.localchat.voice.WakeService

class MainActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { App(vm) }
        if (savedInstanceState == null) openFrom(intent)
        WakeService.sync(applicationContext) // starts always-listening if Android refused it earlier (after a restart)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openFrom(intent)
    }

    /** A talk asked to carry on in the app: shows its chat. */
    private fun openFrom(intent: Intent) {
        intent.getStringExtra(CHAT)?.let(vm::openChat)
    }

    companion object {
        /** Extra: the id of a chat to show. */
        const val CHAT = "chat"
    }
}
