package app.localchat.settings

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.content.SharedPreferences
import android.os.SystemClock
import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import androidx.lifecycle.compose.LifecycleStartEffect
import app.localchat.core.tr
import kotlinx.coroutines.launch

/**
 * Whether the app asks for the phone's own fingerprint, face or PIN before it shows anything, and
 * whether Android may show it in recent apps. There is one for the whole app ([of]).
 */
class AppLock private constructor(private val prefs: SharedPreferences) {
    var on by mutableStateOf(prefs.getBoolean(ON, false)); private set

    /** How long the app may be away before it asks again, in milliseconds. */
    var after by mutableLongStateOf(prefs.getLong(AFTER, 60_000)); private set
    var hidden by mutableStateOf(prefs.getBoolean(HIDDEN, false)); private set

    /** Nothing of the person's is shown while it is locked, which it is when the app starts. */
    var locked by mutableStateOf(on); private set

    /** Whether someone who opened the app now would have to unlock it first: then nothing of it shows outside the app either. */
    val closed get() = on && (locked || shown == 0 && SystemClock.elapsedRealtime() - leftAt > after)
    private var shown = 0
    private var leftAt = 0L

    fun turn(on: Boolean) {
        this.on = on
        prefs.edit { putBoolean(ON, on) }
        if (!on) locked = false
    }

    fun askAfter(ms: Long) {
        after = ms
        prefs.edit { putLong(AFTER, ms) }
    }

    fun hide(on: Boolean) {
        hidden = on
        prefs.edit { putBoolean(HIDDEN, on) }
    }

    fun open() {
        locked = false
        leftAt = SystemClock.elapsedRealtime()
    }

    /** One of the app's screens came into view at [now]. */
    fun shown(now: Long = SystemClock.elapsedRealtime()) {
        // Turning the phone, or going from one screen of the app to another, leaves for a moment too.
        if (shown++ == 0 && on && now - leftAt > maxOf(after, MOMENT_MS)) locked = true
    }

    fun left(now: Long = SystemClock.elapsedRealtime()) {
        if (--shown == 0) leftAt = now
    }

    companion object {
        @Volatile private var one: AppLock? = null

        fun of(context: Context): AppLock = one ?: synchronized(this) { one ?: AppLock(context.applicationContext.getSharedPreferences("lock", Context.MODE_PRIVATE)).also { one = it } }

        private const val MOMENT_MS = 2_000L
        private const val ON = "on"
        private const val AFTER = "after"
        private const val HIDDEN = "hidden"
    }
}

/** Shows [content] unless the app is locked, and keeps it out of recent apps when the person wants that. */
@Composable
fun Locked(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val lock = remember { AppLock.of(context) }
    val window = LocalActivity.current?.window
    LaunchedEffect(lock.hidden) { window?.setFlags(if (lock.hidden) WindowManager.LayoutParams.FLAG_SECURE else 0, WindowManager.LayoutParams.FLAG_SECURE) }
    LifecycleStartEffect(lock) {
        lock.shown()
        onStopOrDispose { lock.left() }
    }
    // What was open behind the lock comes back as it was.
    val behind = rememberSaveableStateHolder()
    if (lock.locked) Door(lock) else behind.SaveableStateProvider("app") { content() }
}

/** Asks for the phone's own lock, at once and whenever tapped. */
@Composable
private fun Door(lock: AppLock) {
    val keyguard = LocalContext.current.getSystemService(KeyguardManager::class.java)
    val check = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { if (it.resultCode == Activity.RESULT_OK) lock.open() }
    @Suppress("DEPRECATION") // the one way that works from Android 8 on, with fingerprint, face and PIN alike
    val ask = { keyguard.createConfirmDeviceCredentialIntent(tr("LocalAI is locked"), tr("Unlock it as you unlock your phone."))?.let(check::launch) ?: lock.open() } // the phone has no lock any more
    var asked by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) { if (!asked) { asked = true; ask() } }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically)) {
            Icon(Icons.Outlined.Lock, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.primary)
            Text(tr("LocalAI is locked"), style = MaterialTheme.typography.titleLarge)
            Button(onClick = { ask() }) { Text(tr("Unlock")) }
        }
    }
}
