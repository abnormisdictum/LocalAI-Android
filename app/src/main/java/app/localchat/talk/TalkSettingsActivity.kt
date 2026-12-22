package app.localchat.talk

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.localchat.settings.Locked

/**
 * Talk's settings as its settings screen shows them. A change made here shows at once; one made
 * elsewhere (the talk window, the notification) shows when the screen comes back into view.
 */
class TalkPrefs(private val store: TalkStore) {
    var settings by mutableStateOf(store.load()); private set

    /** Until when listening is paused; 0 when it isn't. */
    var pausedUntil by mutableStateOf(store.pausedUntil); private set

    fun unpause() {
        store.pausedUntil = 0
        pausedUntil = 0
    }

    fun update(change: (TalkSettings) -> TalkSettings) {
        settings = store.update(change)
    }

    /** Reads the saved settings again. */
    fun refresh() {
        settings = store.load()
        pausedUntil = store.pausedUntil
    }
}

/** The Talk assistant's settings, opened from the app's Settings or the listening notification. */
class TalkSettingsActivity : ComponentActivity() {
    private val prefs by lazy { TalkPrefs(TalkStore.of(this)) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { TalkTheme { Locked { TalkSettingsScreen(prefs, onBack = ::finish) } } }
    }

    override fun onStart() {
        super.onStart()
        prefs.refresh()
    }
}
