package app.localchat.inbox

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationCompat
import androidx.core.app.RemoteInput
import androidx.core.content.edit
import app.localchat.MainActivity
import app.localchat.R
import app.localchat.chat.Chat
import app.localchat.chat.Line
import app.localchat.core.Page
import app.localchat.core.Place
import app.localchat.core.tr
import app.localchat.phone.Widget
import app.localchat.settings.AppLock
import app.localchat.talk.About
import app.localchat.talk.AssistantService
import app.localchat.talk.Spoken
import app.localchat.talk.TalkActivity
import app.localchat.talk.isLate
import app.localchat.talk.maySpeakNow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** What a notification shows on the lock screen; opened, the phone always shows all of it. */
enum class LockScreen(private val words: String) {
    HIDDEN("Only that something is there"),
    TITLE("The title"),
    FULL("Everything");

    val label get() = tr(words)
}

/** What the person was told of already: the newest item of the inbox ([last]) and the ids of the [asks]. */
data class Told(val last: Long = 0, val asks: Set<String> = emptySet()) {
    fun news(mail: Mail) = mail.news.filter { !it.read && it.id > last && it.progress == null }

    fun asks(mail: Mail) = mail.asks.filter { it.id !in asks }

    /** With all of [mail] told. Asks that no longer wait are forgotten. */
    fun and(mail: Mail) = Told(maxOf(last, mail.news.maxOfOrNull(News::id) ?: 0), mail.asks.map(Ask::id).toSet())
}

/**
 * The phone's notifications about the server: whether they are [on], what the lock screen shows, and
 * showing them. What there is to show comes over the app's own connection (see [NewsService]); no push
 * service takes part. It keeps no words of a chat: only what was told already and which chats a reply is
 * awaited in. There is one for the whole app ([of]).
 */
class Alerts private constructor(val context: Context) {
    private val prefs: SharedPreferences = context.getSharedPreferences("alerts", Context.MODE_PRIVATE)
    private val manager = context.getSystemService(NotificationManager::class.java)

    /** The person's choice; without Android's permission nothing shows all the same (see [allowed]). */
    var on by mutableStateOf(prefs.getBoolean(ON, false)); private set
    var lockScreen by mutableStateOf(LockScreen.entries.firstOrNull { it.name == prefs.getString(LOCK, null) } ?: LockScreen.HIDDEN); private set

    val allowed get() = manager.areNotificationsEnabled()

    /** Null until the server's inbox was seen once. */
    private var told: Told?
        get() = if (prefs.contains(LAST)) Told(prefs.getLong(LAST, 0), prefs.getStringSet(ASKS, null).orEmpty()) else null
        set(value) = prefs.edit { putLong(LAST, value!!.last); putStringSet(ASKS, value.asks) }

    private val waiting = MutableStateFlow(prefs.getStringSet(AWAITED, null).orEmpty())

    /** The chats whose reply the person left before it was done. */
    val awaited: StateFlow<Set<String>> get() = waiting

    /** While the app is on screen it shows everything itself. */
    @Volatile private var onScreen = false

    /** Turns notifications on or off. What the inbox holds at that moment is old news. */
    fun turn(on: Boolean) {
        this.on = on
        prefs.edit { putBoolean(ON, on) }
        clear()
        NewsService.sync(context)
    }

    fun show(on: LockScreen) {
        lockScreen = on
        prefs.edit { putString(LOCK, on.name) }
    }

    /** The person sees the inbox in the app: nothing in it is news any more, and what is gone from it goes from the phone. */
    fun seen(mail: Mail) {
        told = (told ?: Told()).and(mail)
        tidy(mail)
    }

    /** The person left the app while replies were being written in [chats]. */
    fun left(chats: Set<String>) {
        onScreen = false
        if (on) await(chats)
    }

    /** The person is back in the app, which shows replies itself. */
    fun back() {
        onScreen = true
        await(emptySet())
        shown { it.startsWith(CHAT) }.forEach(::cancel)
    }

    /** Waits for the replies in [chats], and no others. */
    fun await(chats: Set<String>) {
        waiting.value = chats
        prefs.edit { putStringSet(AWAITED, chats) }
    }

    fun forget(chat: String) = await(waiting.value - chat)

    /** Forgets everything about this server, for another one. */
    fun clear() {
        prefs.edit { remove(LAST); remove(ASKS); remove(HEARD) }
        await(emptySet())
        shown { true }.forEach(::cancel)
    }

    /**
     * What in [mail] an agent may still want to talk about; each is given once. It is counted apart from
     * what was [told], for a talk starts also while the app is on screen and shows the inbox itself.
     */
    fun unheard(mail: Mail): List<News> {
        val last = if (prefs.contains(HEARD)) prefs.getLong(HEARD, 0) else told?.last
        val now = Told(last ?: 0)
        prefs.edit { putLong(HEARD, now.and(mail).last) }
        return if (last == null) emptyList() else now.news(mail).take(MOST)
    }

    /** The server's inbox now holds [mail]: shows what is new in it, unless the app is on screen. An agent that wants to talk about news in it (its [calls]) starts a talk in any case. */
    fun arrived(mail: Mail, calls: Map<News, Chat> = emptyMap()) {
        Widget.refresh(context)
        val before = told
        if (!onScreen && before != null) { // the first look at a server only learns what is there
            before.asks(mail).forEach(::tell)
            before.news(mail).filter { it !in calls }.take(MOST).forEach(::tell)
        }
        calls.keys.forEachIndexed { index, news -> call(news, first = index == 0) }
        seen(mail)
    }

    /** The reply awaited in [chat] is done; [lines] end with it. */
    fun replied(chat: Chat, lines: List<Line>) {
        forget(chat.id)
        if (!onScreen) lines.lastOrNull { it.role == "assistant" }?.let { tell(chat, Spoken.text(it.text)) }
    }

    /** What a chat that runs on this phone has to say while the app is away: its answer, or that it waits for the person. */
    fun local(chat: Chat, words: String, needsYou: Boolean) =
        post(CHAT + chat.id, if (needsYou) NEEDS_YOU else REPLIES, if (needsYou) tr("Needs you") else tr("Reply ready"), chat.title.ifBlank { tr("Your chat") }, Spoken.text(words), Opened(chat = chat.id)) {}

    private fun tell(ask: Ask) = post(ASK + ask.id, NEEDS_YOU, tr("Needs your approval"), ask.title, ask.text, Opened(inbox = true)) {
        // Before Android 12 a button also works on a locked phone that shows it, and approving there would need no unlocking.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S || lockScreen != LockScreen.FULL) {
            ask.yes?.takeIf { !ask.web }?.let { addAction(button(ask.yesLabel, AlertReceiver.answer(context, ASK + ask.id, it), locked = true)) }
            ask.no?.takeIf { !ask.web }?.let { addAction(button(ask.noLabel, AlertReceiver.answer(context, ASK + ask.id, it), locked = true)) }
        }
    }

    private fun tell(news: News) = post(NEWS + news.id, if (news.needsYou) NEEDS_YOU else UPDATES, if (news.needsYou) tr("Needs you") else tr("News"), news.title, news.body, Opened(chat = news.chat, inbox = true)) {
        addAction(button(tr("Mark read"), AlertReceiver.read(context, NEWS + news.id, news.id), locked = false))
    }

    /** An agent wants to talk about [news]: it begins at once when it may, and otherwise rings. The notification stays, silent, until the talk has begun. */
    private fun call(news: News, first: Boolean) {
        val about = About(news.chat ?: return, NEWS + news.id)
        val speaks = first && !isLate(news) && maySpeakNow(context)
        post(about.tag, TALKS, tr("Wants to talk"), news.title.removeSuffix(" finished"), Spoken.text(news.body), Opened(chat = about.chat)) {
            setSilent(speaks)
            addAction(talk(about))
            addAction(button(tr("Not now"), AlertReceiver.dismiss(context, about.tag), locked = false))
        }
        if (speaks) AssistantService.talk(about)
    }

    /** The button that opens a talk [about] an answer, once the phone is unlocked. */
    private fun talk(about: About) =
        button(tr("Talk"), PendingIntent.getActivity(context, 0, TalkActivity.intent(context, about).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT), locked = true)

    private fun tell(chat: Chat, answer: String) = post(CHAT + chat.id, REPLIES, tr("Reply ready"), chat.title.ifBlank { tr("Your chat") }, answer, Opened(chat = chat.id)) {
        if (chat.id.isNotEmpty()) {
            addAction(talk(About(chat.id, CHAT + chat.id)))
            addAction(
                NotificationCompat.Action.Builder(0, tr("Reply"), AlertReceiver.reply(context, CHAT + chat.id, chat.id))
                    .addRemoteInput(RemoteInput.Builder(AlertReceiver.WORDS).setLabel(tr("Message")).build())
                    .setAuthenticationRequired(true).build(),
            )
        }
    }

    /** Something the person asked for is made, and is at [path]; or it isn't, and [why]. */
    fun made(title: String, path: String?, why: String = "") {
        if (!onScreen) post(MADE + title, REPLIES, if (path == null) tr("Couldn't be made") else tr("Ready"), title, why, Opened(page = if (path == null) Page(Place.CREATE) else Page(Place.MADE, path))) {}
    }

    /** Says in place of notification [tag] how its button went. */
    fun result(tag: String, title: String, text: String) = post(tag, UPDATES, "LocalAI", title, text, Opened(inbox = true)) { setTimeoutAfter(RESULT_MS) }

    fun cancel(tag: String) = manager.cancel(tag, ID)

    private fun button(label: String, call: PendingIntent, locked: Boolean) = NotificationCompat.Action.Builder(0, label, call).setAuthenticationRequired(locked).build()

    /** Where a tap leads: a page, a chat, or the inbox. */
    private data class Opened(val chat: String? = null, val inbox: Boolean = false, val page: Page? = null)

    private fun post(tag: String, channel: Pair<String, String>, kind: String, title: String, text: String, opened: Opened, more: NotificationCompat.Builder.() -> Unit) {
        if (!allowed) return
        val closed = AppLock.of(context).closed
        manager.createNotificationChannel(NotificationChannel(channel.first, channel.second, if (channel == NEEDS_YOU || channel == TALKS) NotificationManager.IMPORTANCE_HIGH else NotificationManager.IMPORTANCE_DEFAULT))
        val tap = Intent(context, MainActivity::class.java).setAction(MainActivity.OPEN).setData(Uri.fromParts("alert", tag, null)).putExtra(MainActivity.CHAT, opened.chat).putExtra(MainActivity.PAGE, opened.page?.write())
        fun plain() = NotificationCompat.Builder(context, channel.first).setSmallIcon(R.drawable.ic_notification).setSubText(kind)
        manager.notify(
            tag, ID,
            plain().run { if (closed) setContentTitle(NOTHING_SAID) else setContentTitle(title).setContentText(text).setStyle(NotificationCompat.BigTextStyle().bigText(text.take(LONGEST))) }
                .setContentIntent(PendingIntent.getActivity(context, 0, tap, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
                .setAutoCancel(true)
                .setVisibility(if (lockScreen == LockScreen.FULL) NotificationCompat.VISIBILITY_PUBLIC else NotificationCompat.VISIBILITY_PRIVATE)
                .setPublicVersion(plain().setContentTitle(if (lockScreen == LockScreen.TITLE && !closed) title else NOTHING_SAID).build())
                .apply { if (!closed) more() }.build(), // nobody should answer what they can't read
        )
    }

    /** Takes away what was read, answered or deleted elsewhere. */
    private fun tidy(mail: Mail) {
        val current = mail.asks.map { ASK + it.id } + mail.news.filterNot(News::read).map { NEWS + it.id }
        shown { !it.startsWith(CHAT) && !it.startsWith(MADE) && it !in current }.forEach(::cancel)
    }

    private fun shown(which: (String) -> Boolean) = manager.activeNotifications.filter { it.id == ID }.mapNotNull { it.tag }.filter(which)

    companion object {
        @SuppressLint("StaticFieldLeak") // it holds the app itself, which lives as long
        @Volatile private var one: Alerts? = null

        fun of(context: Context): Alerts = one ?: synchronized(this) { one ?: Alerts(context.applicationContext).also { one = it } }

        /** All share one id, and differ by their tag; the wake phrase's own notification has another. */
        private const val ID = 2
        private const val ASK = "ask:"
        private const val NEWS = "news:"
        private const val CHAT = "chat:"
        private const val MADE = "made:"

        /** The most news shown at once; the rest is in the inbox. */
        private const val MOST = 5
        private const val LONGEST = 1_000
        private val NOTHING_SAID get() = tr("LocalAI has something for you")
        private const val RESULT_MS = 60_000L

        private val NEEDS_YOU = "needs_you" to tr("Needs you")
        private val TALKS = "talks" to tr("Agents that want to talk")
        private val REPLIES = "replies" to tr("Replies")
        private val UPDATES = "news" to tr("News from your server")

        private const val ON = "on"
        private const val LOCK = "lock_screen"
        private const val LAST = "last"
        private const val HEARD = "heard"
        private const val ASKS = "asks"
        private const val AWAITED = "awaited"
    }
}
