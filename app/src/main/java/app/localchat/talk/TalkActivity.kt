package app.localchat.talk

import android.Manifest
import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope

/** Keeps the talk going when the screen turns. The starting intent's [TalkActivity.THREAD] is the thread it carries on in, if any. */
class TalkModel(app: Application, extras: SavedStateHandle) : AndroidViewModel(app) {
    val talk = Talk(app, viewModelScope, extras[TalkActivity.THREAD])

    override fun onCleared() = talk.stop()
}

/**
 * The talk sheet over whatever is on screen. Every way into the Talk assistant opens it: the phone's
 * assistant gesture, the wake phrase, the app-icon shortcut, "Try a talk" and a talk thread's
 * "Continue by talking". It closes when the person leaves it.
 */
class TalkActivity : ComponentActivity() {
    private val model: TalkModel by viewModels()

    private val askMicrophone = registerForActivityResult(ActivityResultContracts.RequestPermission()) { allowed -> if (allowed) model.talk.start() else finish() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1 && TalkStore.of(this).load().onLockScreen) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        }
        setContent { TalkTheme { TalkSheet(model.talk, onClose = ::finish) } }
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

    companion object {
        /** Extra: the id of the talk thread to carry on in. */
        const val THREAD = "thread"

        /** Opens the talk sheet, carrying on in talk thread [thread] when given. */
        fun intent(context: Context, thread: String? = null): Intent = Intent(context, TalkActivity::class.java).putExtra(THREAD, thread)
    }
}
