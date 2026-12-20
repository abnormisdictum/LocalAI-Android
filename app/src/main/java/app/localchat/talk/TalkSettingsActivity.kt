package app.localchat.talk

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Talk's settings as its settings screen shows them. A change made here shows at once; one made
 * elsewhere (the talk window, the notification) shows when the screen comes back into view.
 */
class TalkPrefs(private val store: TalkStore) {
    var settings by mutableStateOf(store.load()); private set

    fun update(change: (TalkSettings) -> TalkSettings) {
        settings = store.update(change)
    }

    /** Reads the saved settings again. */
    fun refresh() {
        settings = store.load()
    }
}

/** The Talk assistant's settings, opened from the app's Settings or the listening notification. */
class TalkSettingsActivity : ComponentActivity() {
    private val prefs by lazy { TalkPrefs(TalkStore.of(this)) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { TalkTheme { TalkSettingsScreen(prefs, onBack = ::finish) } }
    }

    override fun onStart() {
        super.onStart()
        prefs.refresh()
    }
}
