package app.localchat.voice

import android.Manifest
import android.app.Application
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.localchat.MainActivity
import app.localchat.ui.AppTheme
import app.localchat.ui.TalkSheet

/** Keeps the talk going when the screen turns. */
class TalkModel(app: Application) : AndroidViewModel(app) {
    val talk = Talk(app, viewModelScope)

    override fun onCleared() = talk.stop()
}

/** The talk sheet over whatever is on screen; it closes when the person leaves it. */
class TalkActivity : ComponentActivity() {
    private val model: TalkModel by viewModels()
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

    /** Leaving the sheet ends the talk: listening never goes on out of sight. */
    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) finish()
    }

    /** Opens this talk's chat in the app, to read it or carry on by typing. */
    private fun openChat() {
        model.talk.stop()
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra(MainActivity.CHAT, model.talk.chat?.id))
        finish()
    }
}
