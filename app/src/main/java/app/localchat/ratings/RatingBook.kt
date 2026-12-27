package app.localchat.ratings

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.localchat.Feedback
import app.localchat.Session
import app.localchat.chat.Chat
import java.io.IOException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONException

/**
 * The ratings of the open chat. One is shown at once and then saved; changes go to the server one
 * after the other, also when the chat was left meanwhile.
 */
class RatingBook(private val session: Session, private val feedback: Feedback) {
    private var chat: String? = null
    private var ratings by mutableStateOf(emptyList<Rating>())
    private val saving = Mutex()

    /** The rating the person is asked about: what was wrong with the reply. */
    var asked by mutableStateOf<Rating?>(null)

    /** Shows the ratings of the chat [id]. Without them the chat works as well, so a failure is no error. */
    suspend fun open(id: String?) {
        if (id != chat) {
            chat = id
            ratings = emptyList()
            asked = null
        }
        if (id == null) return
        try {
            val read = saving.withLock { Ratings.of(session.http, id) }
            if (chat == id) ratings = read
        } catch (_: IOException) {
        } catch (_: JSONException) { // a damaged file; rating a reply says so
        }
    }

    /** The rating of the reply that [draft] is about, if it has one. */
    fun of(draft: Rating) = ratings.find(draft::sameReply)

    /** Rates a reply, in place of what was said of it before. */
    fun rate(chat: Chat, rating: Rating) = put(chat) { with(it, rating) }

    fun takeBack(chat: Chat, rating: Rating) = put(chat) { it.filterNot(rating::sameReply) }

    /** [rate], for one who waits until it is saved. */
    suspend fun save(chat: Chat, rating: Rating) = change(chat) { with(it, rating) }

    /** [takeBack], for one who waits until it is gone. */
    suspend fun remove(chat: Chat, rating: Rating) = change(chat) { it.filterNot(rating::sameReply) }

    private fun with(all: List<Rating>, rating: Rating) = all.filterNot(rating::sameReply) + rating

    private fun put(chat: Chat, change: (List<Rating>) -> List<Rating>) {
        val before = ratings
        ratings = change(before)
        feedback.attempt(onFailure = { if (this.chat == chat.id) { ratings = before; asked = null } }) { change(chat, change) }
    }

    private suspend fun change(chat: Chat, change: (List<Rating>) -> List<Rating>) {
        val http = session.http // of the server the chat is on, should the person pick another one meanwhile
        saving.withLock {
            val now = Ratings.change(http, chat, change)
            if (this.chat == chat.id) ratings = now
        }
    }
}
