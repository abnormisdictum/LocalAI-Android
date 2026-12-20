package app.localchat.talk

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Talk's settings as screens read them: always the saved ones, also after a change from the talk window or the notification. */
class TalkPrefs(context: Context) {
    private val store = TalkStore.of(context)
    var settings by mutableStateOf(store.load()); private set
    private val saved = store.onSaved { settings = store.load() }

    fun update(change: (TalkSettings) -> TalkSettings) = store.update(change)
}

/** The Talk assistant's settings, opened from the app's Settings or the listening notification. */
class TalkSettingsActivity : ComponentActivity() {
    private val prefs by lazy { TalkPrefs(this) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { TalkTheme { TalkSettingsScreen(prefs, onBack = ::finish) } }
    }
}
