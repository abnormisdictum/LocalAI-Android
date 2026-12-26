package app.localchat.talk

import android.app.NotificationManager
import android.content.Context
import android.media.AudioManager
import android.os.Bundle
import android.os.PowerManager
import app.localchat.chat.Chat
import app.localchat.chat.Chats
import app.localchat.core.Http
import app.localchat.inbox.News
import app.localchat.settings.AppLock
import java.time.Duration
import java.time.Instant
import java.time.OffsetDateTime

/** The app's own [chat] whose last answer a talk begins with, and the notification [tag] that the talk takes the place of. */
data class About(val chat: String, val tag: String) {
    fun bundle() = Bundle().apply { putString(CHAT, chat); putString(TAG, tag) }

    companion object {
        const val CHAT = "about_chat"
        const val TAG = "about_tag"

        fun of(extras: Bundle?): About? = extras?.getString(CHAT)?.let { About(it, extras.getString(TAG).orEmpty()) }
    }
}

/**
 * Those of [news] that automations in [callers] brought, each with the chat of its run. The chats are
 * looked up in the server's list: reading a chat itself would mark its news as read.
 */
suspend fun Http.calls(news: List<News>, callers: List<String>): Map<News, Chat> {
    val runs = news.filter { it.source == "trigger" && !it.failed && !it.needsYou && it.chat != null }
    if (runs.isEmpty() || callers.isEmpty()) return emptyMap()
    val chats = Chats.ofAutomations(this).filter { it.originId in callers }.associateBy(Chat::id)
    return runs.mapNotNull { item -> chats[item.chat]?.let { item to it } }.toMap()
}

/** Whether [news] arrived long after it happened, as when the phone was offline. */
fun isLate(news: News, now: Instant = Instant.now()): Boolean =
    runCatching { OffsetDateTime.parse(news.at).toInstant() }.getOrNull()?.let { Duration.between(it, now) > LATE } ?: false

private val LATE = Duration.ofMinutes(10)

/**
 * Whether an agent may begin to speak by itself now: the person wants that, uses the phone, and isn't
 * in a call, in another talk or on Do Not Disturb. Otherwise it rings.
 */
fun maySpeakNow(context: Context): Boolean {
    val settings = TalkStore.of(context).load()
    return settings.speakAtOnce && settings.readAloud && AssistantService.current != null && !Mic.held &&
        !isLocked(context) && !AppLock.of(context).closed &&
        context.getSystemService(PowerManager::class.java).isInteractive &&
        context.getSystemService(AudioManager::class.java).mode == AudioManager.MODE_NORMAL &&
        context.getSystemService(NotificationManager::class.java).currentInterruptionFilter == NotificationManager.INTERRUPTION_FILTER_ALL
}
