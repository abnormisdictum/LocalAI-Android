package app.localchat.browser

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import app.localchat.ui.AppTheme

/** The live view: the chat's browser page as the model works in it. The person can use it here too, or take it over. */
class BrowserActivity : ComponentActivity() {
    private val chat get() = intent.getStringExtra(CHAT).orEmpty()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { AppTheme { LiveView(Engine.tabs[chat], hold = ::hold, stop = { BrowserService.tell(BrowserService.STOP, chat) }, keep = ::keep, end = ::end, onClose = ::finish) } }
    }

    /** Leaving the page for good gives it back to the model, which would wait for ever otherwise. */
    override fun onDestroy() {
        if (isFinishing) hold(false)
        super.onDestroy()
    }

    private fun hold(on: Boolean) {
        val pages = Engine.tabs[chat]?.takeIf { it.held != on } ?: return
        pages.hold(on)
        BrowserService.tell(BrowserService.HOLD, chat, on)
    }

    /** Whether the person wants [offer] on their server. The app fetches it, or has it dropped. */
    private fun keep(offer: Offer, on: Boolean) {
        offer.answered = true
        BrowserService.tell(BrowserService.KEEP, chat, on)
    }

    /** Closes the browser: the app saves the chat first. */
    private fun end() {
        BrowserService.tell(BrowserService.END, chat)
        finish()
    }

    companion object {
        /** Extra: the tab to show (LocalChats.tab: named after the chat it opened in, and kept when the chat is saved under a new id). */
        const val CHAT = "chat"
    }
}
