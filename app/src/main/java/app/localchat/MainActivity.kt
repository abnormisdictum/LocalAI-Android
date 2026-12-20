package app.localchat

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import app.localchat.ui.App
import app.localchat.talk.WakeService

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

    /** The "New chat" shortcut was used. */
    private fun openFrom(intent: Intent) {
        if (intent.action == NEW_CHAT) vm.startChat()
    }

    companion object {
        /** Action of the app icon's "New chat" shortcut (res/xml/shortcuts.xml). */
        const val NEW_CHAT = "app.localchat.action.NEW_CHAT"
    }
}
