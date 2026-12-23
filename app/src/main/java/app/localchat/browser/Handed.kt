package app.localchat.browser

import android.content.Context
import android.net.Uri
import app.localchat.chat.pending
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Copies of the files a web page is given, since the engine takes files only, not what Android's
 * picker returns. They are gone when the browser ends.
 */
object Handed {
    private fun folder(context: Context) = File(context.cacheDir, "browser")

    /** A copy of what is at [uri], under its own name. */
    suspend fun copy(context: Context, uri: Uri): File = withContext(Dispatchers.IO) {
        val picked = context.contentResolver.pending(uri)
        val name = File(picked.name).name.ifEmpty { "file" }
        File(folder(context), UUID.randomUUID().toString()).apply { mkdirs() }.resolve(name).also { copy ->
            picked.upload(context.contentResolver).open().use { from -> copy.outputStream().use(from::copyTo) }
        }
    }

    fun clear(context: Context) {
        folder(context).deleteRecursively()
    }
}
