package app.localchat.browser

import android.content.Context
import android.net.Uri
import app.localchat.chat.pending
import app.localchat.core.saveTo
import java.io.File
import java.io.InputStream
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Files on their way between the person and a web page: copies of those a page is given, since the
 * engine takes files only, not what Android's picker returns, and those a page gives, until they are
 * on the server. All are gone when the browser ends.
 */
object Handed {
    private fun folder(context: Context) = File(context.cacheDir, "browser")

    /** A copy of what is at [uri], under its own name. */
    suspend fun copy(context: Context, uri: Uri): File = withContext(Dispatchers.IO) {
        val picked = context.contentResolver.pending(uri)
        val name = File(picked.name).name.ifEmpty { "file" }
        place(context, name).also { copy ->
            picked.upload(context.contentResolver).open().use { from -> copy.outputStream().use(from::copyTo) }
        }
    }

    /** Fetches a page's file from [open] under [name], unless it is larger than [limit] bytes (0 for any). */
    suspend fun keep(context: Context, name: String, limit: Long, open: () -> InputStream): File = withContext(Dispatchers.IO) {
        val copy = place(context, File(name).name.ifEmpty { "file" })
        try {
            open().use { from -> copy.outputStream().use { to -> from.saveTo(to, if (limit > 0) limit else Long.MAX_VALUE) } }
            copy
        } catch (failure: Throwable) {
            done(copy)
            throw failure
        }
    }

    /** Throws [copy] away. */
    fun done(copy: File) {
        copy.parentFile?.deleteRecursively()
    }

    private fun place(context: Context, name: String) = File(folder(context), UUID.randomUUID().toString()).apply { mkdirs() }.resolve(name)

    fun clear(context: Context) {
        folder(context).deleteRecursively()
    }
}
