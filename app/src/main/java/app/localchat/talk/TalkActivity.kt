package app.localchat.talk

import android.Manifest
import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewModelScope
import app.localchat.MainActivity
import app.localchat.chat.chatTalk
import app.localchat.inbox.Alerts
import app.localchat.settings.AppLock
import app.localchat.settings.Settings
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Keeps the talk going when the screen turns. The starting intent says which app chat it is about ([About]) or which thread it carries on in ([TalkActivity.THREAD]), if any. */
class TalkModel(app: Application, extras: SavedStateHandle) : AndroidViewModel(app) {
    val talk = extras.get<String>(About.CHAT)?.let { Talk(app, viewModelScope, it, chatTalk(TalkStore.of(app).load(), Settings(app).load()), speaksFirst = true) }
        ?: Talk(app, viewModelScope, extras[TalkActivity.THREAD])

    override fun onCleared() = talk.stop()
}

/**
 * The talk sheet over whatever is on screen. Every way into the Talk assistant opens it: the phone's
 * assistant gesture, the wake phrase, the app-icon shortcut, "Try a talk" and a talk thread's
 * "Continue by talking", and an agent that starts a talk. It closes when the person leaves it.
 */
class TalkActivity : ComponentActivity() {
    private val model: TalkModel by viewModels()

    private val askMicrophone = registerForActivityResult(ActivityResultContracts.RequestPermission()) { allowed -> if (allowed) model.talk.start() else finish() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val about = About.of(intent.extras)
        if (about != null && AppLock.of(this).closed) {
            startActivity(MainActivity.open(this, about.chat)) // the app asks for the phone's lock first
            return finish()
        }
        if (about == null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1 && TalkStore.of(this).load().onLockScreen) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        }
        setContent { TalkTheme(model.talk.connection.config) { TalkSheet(model.talk, onClose = ::finish) } }
        if (savedInstanceState == null) {
            WakeService.sync(applicationContext) // starts always-listening if Android refused it earlier (after a restart)
            if (about == null) return begin()
            Alerts.of(this).cancel(about.tag)
            lifecycleScope.launch { if (unlocked()) begin() else finish() }
        }
    }

    private fun begin() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) model.talk.start()
        else askMicrophone.launch(Manifest.permission.RECORD_AUDIO)
    }

    /** Whether the phone is unlocked, or is within moments: a button on the lock screen opens the sheet while the lock still goes away. */
    private suspend fun unlocked() = withTimeoutOrNull(UNLOCKING_MS) { while (isLocked(this@TalkActivity)) delay(100); true } ?: false

    /** Leaving the sheet ends the talk: listening never goes on out of sight. */
    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) finish()
    }

    companion object {
        /** Extra: the id of the talk thread to carry on in. */
        const val THREAD = "thread"

        private const val UNLOCKING_MS = 3_000L

        /** Opens the talk sheet, carrying on in talk thread [thread] when given. */
        fun intent(context: Context, thread: String? = null): Intent = Intent(context, TalkActivity::class.java).putExtra(THREAD, thread)

        /** Opens the talk sheet with the answer it is [about]. */
        fun intent(context: Context, about: About): Intent = Intent(context, TalkActivity::class.java).setData(Uri.fromParts("alert", about.tag, null)).putExtras(about.bundle())
    }
}
