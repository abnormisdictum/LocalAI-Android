package app.localchat.inbox

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.localchat.Feedback
import app.localchat.Session
import app.localchat.core.Http
import app.localchat.core.ServerConfig
import app.localchat.core.ServerError
import app.localchat.core.tr
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.launch

/**
 * The one connection to the inbox that the app's screens and its notifications share. It stands
 * while either wants it, and who joins later gets the last look at once.
 */
object MailFeed {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var shared: Pair<ServerConfig, SharedFlow<MailSignal>>? = null

    /** Give it a value when the phone has a network again, so a lost connection isn't waited for longer than needed. */
    val online = Channel<Unit>(Channel.CONFLATED)

    /** Someone slow to look only misses what is outdated. */
    @Synchronized fun of(config: ServerConfig): SharedFlow<MailSignal> {
        val server = config.copy(model = "") // choosing a model changes nothing here
        shared?.let { (known, feed) -> if (known == server) return feed }
        return Http(server).followMail(online).conflate()
            .shareIn(scope, SharingStarted.WhileSubscribed(LINGER_MS, replayExpirationMillis = 0), replay = 1)
            .also { shared = server to it }
    }

    /** Long enough for the screen to turn, or for the notifications to take over from the app. */
    private const val LINGER_MS = 5_000L
}

/**
 * The inbox as the app shows it. While the app is on screen it follows the server's live events, so
 * the badge is always right; otherwise it is quiet. [onSeen] hears what it holds each time it was read.
 */
class Inbox(private val session: Session, private val scope: CoroutineScope, private val feedback: Feedback, private val onSeen: (Mail) -> Unit) {
    var mail by mutableStateOf(Mail()); private set
    private var following: Job? = null

    /** Follows the inbox until [rest]. While the server can't be reached, it stays as it was. */
    fun follow() {
        following?.cancel()
        if (session.connected) following = scope.launch { MailFeed.of(session.config).collect { if (it is MailSignal.Now) show(it.mail) } }
    }

    fun rest() {
        following?.cancel()
    }

    /** Forgets this server's inbox, for another server. */
    fun reset() {
        rest()
        mail = Mail()
    }

    suspend fun load() = show(session.http.mail())

    private fun show(mail: Mail) {
        this.mail = mail
        onSeen(mail)
    }

    fun read(news: News) = change { readNews(news.id) }

    fun readAll() = change { readAllNews() }

    fun delete(news: News) = change { deleteNews(news.id) }

    fun deleteRead() = change { deleteReadNews() }

    /** Answers [ask], which leaves the inbox at once and comes back when the server didn't take the answer. */
    fun answer(ask: Ask, yes: Boolean) = (if (yes) ask.yes else ask.no)?.let { call ->
        mail = mail.copy(asks = mail.asks - ask)
        change(onFailure = { mail = mail.copy(asks = mail.asks.filter { it.id != ask.id } + ask) }) { answer(call) }
    }

    /** Runs [call], then shows what the server made of it. */
    private fun change(onFailure: () -> Unit = {}, call: suspend Http.() -> Unit) = feedback.attempt(onFailure) {
        try {
            session.http.call()
        } catch (answered: ServerError) {
            throw if (answered.code == 409) IllegalStateException(tr("This was already answered, or it timed out."), answered) else answered
        }
        load()
    }
}
