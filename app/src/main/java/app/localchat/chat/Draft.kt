package app.localchat.chat

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.localchat.core.Upload
import app.localchat.core.tr
import java.io.File

/** A paste longer than this many characters becomes its own chip instead of filling the message box. */
const val PASTE_CHIP = 250

/**
 * A file on this phone chosen for the next message. [seconds] is a voice note's length; a
 * [temporary] copy (a camera photo, a voice note) is deleted once it is sent or removed.
 */
data class PendingFile(val uri: Uri, val name: String, val mime: String, val size: Long, val seconds: Int = 0, val temporary: File? = null) {
    fun upload(resolver: ContentResolver) = Upload(name, mime, size) { resolver.openInputStream(uri) ?: error(tr("{} can no longer be read", name)) }

    fun discard() {
        temporary?.delete()
    }
}

/** Where photos taken and voice notes recorded for a message wait until they are sent; emptied when the app starts. */
fun outbox(cache: File) = File(cache, "outbox").apply { mkdirs() }

/** A file the person picked with one of Android's pickers, with the name and size the picker gives. */
fun ContentResolver.pending(uri: Uri): PendingFile {
    val (name, size) = query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { row ->
        if (row.moveToFirst()) row.getString(0) to row.getLong(1) else null
    } ?: (uri.lastPathSegment.orEmpty() to 0L)
    return PendingFile(uri, name.ifBlank { "file" }, getType(uri) ?: "application/octet-stream", size)
}

/**
 * The next message while it is being written: the words in the box, the files waiting to go with it
 * and long pastes, each shown as its own chip. It lives with the app's state, so turning the phone
 * keeps it.
 */
class Draft {
    /** The message box: its words, cursor and undo. */
    val box = TextFieldState()
    val text get() = box.text.toString()
    var files by mutableStateOf(emptyList<PendingFile>()); private set
    var pastes by mutableStateOf(emptyList<String>()); private set

    val isEmpty get() = text.isBlank() && files.isEmpty() && pastes.isEmpty()

    /** Stands between the keyboard and the [box]: more than [PASTE_CHIP] characters arriving at once become a paste chip instead. */
    val chips = InputTransformation {
        val new = asCharSequence()
        val start = new.commonPrefixWith(originalText).length
        val end = new.length - minOf(new.commonSuffixWith(originalText).length, originalText.length - start)
        if (end - start > PASTE_CHIP) {
            pastes = pastes + new.substring(start, end)
            replace(start, end, "")
        }
    }

    /** Puts [new] in the box as it is, however long. */
    fun write(new: String) = box.setTextAndPlaceCursorAtEnd(new)

    /** Adds words that were spoken after the ones already there. */
    fun dictate(words: String) {
        if (words.isNotBlank()) write(text.trimEnd() + (if (text.isBlank()) "" else " ") + words.trim())
    }

    /** A message that couldn't be sent comes back, before anything written since. */
    fun giveBack(message: String, unsent: List<PendingFile>) {
        write(listOf(message, text).filter(String::isNotBlank).joinToString("\n\n"))
        files = unsent + files
    }

    fun add(file: PendingFile) {
        files = files + file
    }

    fun remove(file: PendingFile) {
        file.discard()
        files = files - file
    }

    /** Changes paste number [index]; empty text removes it. */
    fun editPaste(index: Int, new: String) {
        pastes = if (new.isBlank()) pastes.filterIndexed { at, _ -> at != index } else pastes.mapIndexed { at, old -> if (at == index) new else old }
    }

    /** The words the model reads (what was typed, then each paste), and the files; the draft is empty afterwards. */
    fun take(): Pair<String, List<PendingFile>> {
        val message = (listOf(text) + pastes).map(String::trim).filter(String::isNotEmpty).joinToString("\n\n")
        return (message to files).also {
            box.clearText()
            files = emptyList()
            pastes = emptyList()
        }
    }
}
