package app.localchat.files

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import app.localchat.core.Errors
import app.localchat.core.Http
import app.localchat.core.tr
import app.localchat.ui.ErrorBanner
import app.localchat.ui.LocalDevMode
import app.localchat.ui.NoticeBanner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Takes files from the server to where the person wants them: a place on the phone, or another app.
 * It works while its page is open; [TakeoutStatus] shows how it goes.
 */
class Takeout(private val context: Context, private val http: Http, private val scope: CoroutineScope, private val detail: Boolean) {
    var doing by mutableStateOf<String?>(null); private set
    var error by mutableStateOf<String?>(null); private set
    var done by mutableStateOf<String?>(null); private set
    private var job: Job? = null

    /** Asks where to put a file, then puts it there; set by [rememberTakeout]. */
    lateinit var save: (Parcel) -> Unit

    /** Copies [parcel] to [place], which Android's picker made; an unfinished copy is removed again. */
    fun put(parcel: Parcel, place: Uri) = run(tr("Saving {}…", parcel.name)) {
        try {
            Files.save(http, parcel) { checkNotNull(context.contentResolver.openOutputStream(place, "wt")) { tr("This place can't be written to.") } }
        } catch (failure: Throwable) {
            val _ = runCatching { DocumentsContract.deleteDocument(context.contentResolver, place) }
            throw failure
        }
        done = tr("Saved {}.", parcel.name)
    }

    /** Hands a copy of [parcel] to the app the person picks. */
    fun share(parcel: Parcel) = run(tr("Getting {}…", parcel.name)) {
        val copy = Files.borrow(http, parcel, context.cacheDir)
        val uri = FileProvider.getUriForFile(context, context.packageName + ".outbox", copy)
        val send = Intent(Intent.ACTION_SEND).setType(Files.mime(parcel.name)).putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        send.clipData = android.content.ClipData.newRawUri(null, uri) // the picker's preview may read it too
        context.startActivity(Intent.createChooser(send, null))
    }

    fun stop() {
        job?.cancel()
    }

    fun clear() {
        error = null
        done = null
    }

    private fun run(what: String, work: suspend () -> Unit) {
        val before = job
        job = scope.launch {
            before?.join()
            clear()
            doing = what
            try {
                work()
            } catch (stopped: CancellationException) {
                throw stopped
            } catch (failure: Exception) {
                error = Errors.describe(failure, detail)
            } finally {
                doing = null
            }
        }
    }
}

@Composable
fun rememberTakeout(http: Http): Takeout {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val detail = LocalDevMode.current
    val takeout = remember { Takeout(context, http, scope, detail) }
    var wanted by rememberSaveable { mutableStateOf<Parcel?>(null) } // Android may restart the app while its picker is open
    val picker = rememberLauncherForActivityResult(NewFile) { place -> if (place != null) wanted?.let { takeout.put(it, place) } }
    takeout.save = { parcel ->
        wanted = parcel
        try { picker.launch(parcel.name) } catch (_: ActivityNotFoundException) { takeout.share(parcel) } // no file picker: another app may keep it
    }
    return takeout
}

/** Asks where to save a file of the server, with its name and type filled in. */
private object NewFile : ActivityResultContract<String, Uri?>() {
    override fun createIntent(context: Context, input: String) =
        Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(Files.mime(input)).putExtra(Intent.EXTRA_TITLE, Files.name(input))

    override fun parseResult(resultCode: Int, intent: Intent?): Uri? = intent?.data?.takeIf { resultCode == android.app.Activity.RESULT_OK }
}

/** What is being saved or shared, that it was, or why not. */
@Composable
fun TakeoutStatus(takeout: Takeout) {
    takeout.doing?.let {
        LinearProgressIndicator(Modifier.fillMaxWidth())
        NoticeBanner(it, tr("Stop"), takeout::stop)
    }
    takeout.error?.let { ErrorBanner(it, tr("Dismiss"), takeout::clear) }
    takeout.done?.let { NoticeBanner(it, tr("OK"), takeout::clear) }
}
