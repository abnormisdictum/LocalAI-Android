package app.localchat

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import app.localchat.core.Page
import app.localchat.inbox.NewsService
import app.localchat.phone.BrowserTask
import app.localchat.settings.Locked
import app.localchat.talk.WakeService
import app.localchat.ui.App
import app.localchat.ui.AppTheme
import app.localchat.updates.Updates

class MainActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { AppTheme { Locked { App(vm) } } }
        if (savedInstanceState == null) openFrom(intent)
        WakeService.sync(applicationContext) // starts always-listening if Android refused it earlier (after a restart)
        NewsService.sync(applicationContext) // likewise the connection for notifications
        Updates(applicationContext).sync() // and the checks for a new version, or their end
    }

    override fun onStart() {
        super.onStart()
        vm.shown()
        BrowserTask.take()?.let(vm::browse)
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

    /** The "New chat" shortcut or a notification was used. */
    private fun openFrom(intent: Intent) = when (intent.action) {
        NEW_CHAT -> intent.getStringExtra(AGENT)?.let(vm::startWith) ?: vm.startChat()
        OPEN -> intent.getStringExtra(PAGE)?.let(Page::read)?.let { vm.goTo = it } ?: vm.openNews(intent.getStringExtra(CHAT))
        else -> Unit
    }

    companion object {
        /** Action of the app icon's "New chat" shortcut (res/xml/shortcuts.xml). */
        const val NEW_CHAT = "app.localchat.action.NEW_CHAT"

        /** Action of a tapped notification: opens the page in [PAGE], the chat named in [CHAT], or the inbox. */
        const val OPEN = "app.localchat.action.OPEN"
        const val CHAT = "chat"

        /** Opens the app on [chat]. */
        fun open(context: Context, chat: String): Intent = Intent(context, MainActivity::class.java).setAction(OPEN).putExtra(CHAT, chat)

        const val PAGE = "page"

        /** With [NEW_CHAT]: the agent to talk to. */
        const val AGENT = "agent"
    }
}
