package app.localchat.browser

import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.PowerManager
import app.localchat.MainActivity
import app.localchat.R
import app.localchat.chat.Chat
import app.localchat.core.LastingService
import app.localchat.core.tr
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** What the chats that run on this phone work on now, for the notification that keeps them going while the app is away. */
object LocalWork {
    /** One chat's work: which [chat] and what it is [doing]. */
    data class Work(val chat: Chat, val doing: String)

    private val all = MutableStateFlow(emptyMap<String, Work>())

    /** By tab. */
    val going: StateFlow<Map<String, Work>> get() = all

    /** Stops all of it, when the person says so in the notification. */
    var onStop: () -> Unit = {}

    fun tell(tab: String, chat: Chat, doing: String) = all.update { it + (tab to Work(chat, doing)) }

    fun done(tab: String) = all.update { it - tab }

    /** Keeps the work going when the app leaves the screen; Android wants this said while it is still there. */
    fun keep(context: Context) = LastingService.run(context, LocalWorkService::class.java, wanted = true)
}

/** Keeps this phone's chats working while the app is away, and says what they do. It ends with the last of them. */
class LocalWorkService : LastingService(6, R.drawable.ic_notification, Triple("local_work", tr("Working on this phone"), tr("Stays while the assistant uses the browser or the phone for you. Silent."))) {
    private var following = false

    private val awake by lazy { getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "localai:local").apply { setReferenceCounted(false) } }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == STOP) LocalWork.onStop()
        if (!say(LocalWork.going.value.values)) return START_NOT_STICKY
        if (!following) scope.launch { LocalWork.going.collect { if (it.isEmpty()) stopSelf() else say(it.values) } }
        following = true
        awake.acquire(AWAKE_MS)
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        if (awake.isHeld) awake.release()
        super.onDestroy()
    }

    private fun say(works: Collection<LocalWork.Work>): Boolean {
        val one = works.firstOrNull()
        return show(
            notification(
                one?.chat?.title.orEmpty().ifBlank { tr("New chat") }, if (works.size > 1) tr("{} chats are working", works.size) else one?.doing.orEmpty(),
                Intent(this, MainActivity::class.java).setAction(MainActivity.OPEN).putExtra(MainActivity.CHAT, one?.chat?.id),
                tr("Stop") to action(STOP),
            ),
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0,
        )
    }

    private companion object {
        const val STOP = "stop"

        /** The longest one turn keeps the phone awake. */
        const val AWAKE_MS = 30 * 60 * 1000L
    }
}
