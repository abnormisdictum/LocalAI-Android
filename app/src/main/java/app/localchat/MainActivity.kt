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

    override fun onStart() {
        super.onStart()
        vm.shown()
    }

    /** Leaving the screen saves browser chats, so nothing said in them is lost if Android closes the app meanwhile. */
    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) vm.hidden()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openFrom(intent)
    }

    /** A talk asked to carry on in the app (shows its chat), or the "New chat" shortcut was used. */
    private fun openFrom(intent: Intent) {
        intent.getStringExtra(CHAT)?.let(vm::openChat)
        if (intent.action == NEW_CHAT) vm.startChat()
    }

    companion object {
        /** Extra: the id of a chat to show. */
        const val CHAT = "chat"

        /** Action of the app icon's "New chat" shortcut (res/xml/shortcuts.xml). */
        const val NEW_CHAT = "app.localchat.action.NEW_CHAT"
    }
}
