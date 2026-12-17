package app.localchat.voice

import android.Manifest
import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import app.localchat.Chat
import app.localchat.MainActivity
import app.localchat.ui.AppTheme
import app.localchat.ui.TalkSheet

/** Keeps the talk going when the screen turns. The starting intent's extras name the chat it continues, if any. */
class TalkModel(app: Application, extras: SavedStateHandle) : AndroidViewModel(app) {
    val talk = Talk(app, viewModelScope, extras.get<String>(TalkActivity.CHAT)?.let { Chat(it, extras[TalkActivity.TITLE] ?: "", extras[TalkActivity.MODEL] ?: "", agentId = extras[TalkActivity.AGENT] ?: "") })

    override fun onCleared() = talk.stop()
}

/** The talk sheet over whatever is on screen; it closes when the person leaves it. */
class TalkActivity : ComponentActivity() {
    private val model: TalkModel by viewModels()

    /** The person asked to see this talk's chat in the app. */
    private var opening = false
    private val askMicrophone = registerForActivityResult(ActivityResultContracts.RequestPermission()) { allowed -> if (allowed) model.talk.start() else finish() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            AppTheme {
                TalkSheet(model.talk, onOpen = ::openChat, onClose = ::finish)
            }
        }
        if (savedInstanceState == null) {
            WakeService.sync(applicationContext) // starts always-listening if Android refused it earlier (after a restart)
            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) model.talk.start()
            else askMicrophone.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    /**
     * Talk and the chat screen are separate: the app hears of the talk's chat only when the talk went
     * on in the chat it shows (to read again what was said) or the person asked to open it.
     */
    override fun finish() {
        model.talk.chat?.takeIf { opening || it.id == intent.getStringExtra(CHAT) }?.let { setResult(RESULT_OK, Intent().putExtra(CHAT, it.id)) }
        super.finish()
    }

    /** Leaving the sheet ends the talk: listening never goes on out of sight. */
    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) finish()
    }

    /** Opens this talk's chat in the app, to read it or carry on by typing; started from the app, the result does that. */
    private fun openChat() {
        model.talk.stop()
        opening = true
        if (callingActivity == null) startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra(MainActivity.CHAT, model.talk.chat?.id))
        finish()
    }

    companion object {
        /** Extras: the chat to continue (its id, title, model and agent); the result's [CHAT] is the chat the talk was saved in. */
        const val CHAT = "chat"
        const val TITLE = "title"
        const val MODEL = "model"
        const val AGENT = "agent"

        /** Opens the talk sheet, continuing [chat], or in a new chat when it is null. */
        fun intent(context: Context, chat: Chat?): Intent = Intent(context, TalkActivity::class.java).apply {
            chat?.let { putExtra(CHAT, it.id).putExtra(TITLE, it.title).putExtra(MODEL, it.model).putExtra(AGENT, it.agentId) }
        }
    }
}
