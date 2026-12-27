package app.localchat.ratings

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material.icons.outlined.ThumbDown
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.localchat.AppViewModel
import app.localchat.chat.Chat
import app.localchat.core.tr
import app.localchat.projects.ago
import app.localchat.ui.DeleteButton
import app.localchat.ui.Hint
import app.localchat.ui.Item
import app.localchat.ui.ListHeader
import app.localchat.ui.ListPadding
import app.localchat.ui.Section
import app.localchat.ui.SideButton
import app.localchat.ui.Tint
import app.localchat.ui.group
import app.localchat.ui.rememberRemote
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

/** How many more chats are read at a time. */
private const val STEP = 30

/** What the page shows: the notes, the rated chats read so far, and whether there are [more]. */
private class Shelf(val notes: List<Note>, val chats: List<RatedChat>, val more: Boolean)

/** One rating and the chat it was given in. */
private class Rated(val chat: RatedChat, val rating: Rating)

/** What the model remembers from ratings, each to be forgotten, and the rated replies, newest first; a tap opens the chat. */
@Composable
fun RatingsScreen(vm: AppViewModel, onBack: () -> Unit) {
    val http = vm.session.http
    var most by rememberSaveable { mutableIntStateOf(STEP) }
    val remote = rememberRemote {
        coroutineScope {
            val notes = async { Notes.all(http) }
            val (chats, more) = Ratings.latest(http, most)
            Shelf(notes.await(), chats, more)
        }
    }
    Section(tr("Ratings"), onBack, remote) {
        val shelf = remote.data ?: return@Section
        val rated = shelf.chats.flatMap { chat -> chat.ratings.map { Rated(chat, it) } }.sortedByDescending { it.rating.at }
        LazyColumn(contentPadding = ListPadding) {
            item { ListHeader(tr("What the model remembers")) }
            if (shelf.notes.isEmpty()) item { Hint(tr("Nothing yet. After a thumbs down you can have it remember what you want instead."), Modifier.padding(horizontal = 12.dp)) }
            group(shelf.notes) { note ->
                Item(note.text, Icons.Outlined.Psychology, if (note.book.agent.isEmpty()) "" else tr("Only for {}", note.book.agent), lines = Int.MAX_VALUE) {
                    DeleteButton(tr("this note")) { remote.act { Notes.forget(http, note) } }
                }
            }
            item { ListHeader(tr("Rated replies")) }
            if (rated.isEmpty()) item { Hint(tr("Nothing yet. Tap a thumb under a reply to rate it."), Modifier.padding(horizontal = 12.dp)) }
            group(rated) {
                Item(it.rating.question.ifEmpty { it.rating.answer }, icon(it.rating), detail(it.rating), tint = if (it.rating.good) Tint.GREEN else Tint.CLAY, onClick = { vm.openChat(it.chat.id) }) {
                    DeleteButton(tr("this rating")) { remote.act { vm.ratings.remove(Chat(it.chat.id, it.chat.title, model = ""), it.rating) } }
                }
            }
            if (shelf.more) item { SideButton(tr("Show more"), Icons.Outlined.ExpandMore, enabled = !remote.busy) { most += STEP; remote.reload() } }
        }
    }
}

private fun icon(rating: Rating) = if (rating.good) Icons.Outlined.ThumbUp else Icons.Outlined.ThumbDown

private fun detail(rating: Rating) = listOf(rating.words.ifEmpty { rating.reason?.title.orEmpty() }, ago(rating.at)).filter(String::isNotEmpty).joinToString(" · ")
