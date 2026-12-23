package app.localchat.browser

import android.content.Context
import androidx.compose.runtime.mutableStateMapOf
import app.localchat.core.tr
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.suspendCancellableCoroutine
import org.mozilla.geckoview.ContentBlocking
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoRuntimeSettings
import org.mozilla.geckoview.WebExtension
import org.mozilla.geckoview.WebExtensionController

/**
 * Firefox's engine, started once in the browser's own process, with sealed-off pages for each chat.
 * Everything here runs on that process's main thread, as GeckoView requires.
 */
object Engine {
    /** How many chats may have a browser open at once; each tab costs memory. */
    const val MAX_TABS = 3

    /** Each chat's pages, by its id; the live view watches this. */
    val tabs = mutableStateMapOf<String, Pages>()

    /** The packed ad blockers: name, assets folder and extension id. */
    private val blockers = listOf(
        Triple("uBlock Origin", "ublock", "uBlock0@raymondhill.net"),
        Triple("Decentraleyes", "decentraleyes", "jid1-BoFifL9Vbdl2zQ@jetpack"),
    )

    private var runtime: GeckoRuntime? = null
    private var helper: WebExtension? = null

    /** Extensions that failed to load, each with the reason, for the person (details in developer mode). */
    var problems = emptyList<String>()
        private set

    /** The chat's pages, opened (and the engine started) on first use. */
    suspend fun pages(context: Context, chat: String): Pages = tabs[chat] ?: run {
        check(tabs.size < MAX_TABS) { tr("The browser is already open in {} chats. Close one of them first.", MAX_TABS) }
        val engine = start(context)
        Pages(context, engine, chat, helper!!).also { tabs[chat] = it }
    }

    /** Closes one chat's pages; its cookies are gone with it. */
    fun close(chat: String) = tabs.remove(chat)?.close()

    /** Closes every page and stops the engine; what pages were given goes too. */
    fun shutdown() {
        tabs.values.forEach(Pages::close)
        tabs.clear()
        runtime?.shutdown()
        runtime = null
    }

    private suspend fun start(context: Context) = runtime ?: GeckoRuntime.create(context.applicationContext, settings()).also { engine ->
        runtime = engine
        engine.warmUp() // the first page needn't wait for a process to show it
        val extensions = engine.webExtensionController
        helper = runCatching { install(extensions, "agent", "agent@localchat.app") }
            .getOrElse { throw IllegalStateException(ExtensionCheck.reason(context, "Page helper", "agent", it)) }
        // The ad blockers are a bonus: if one can't load, the browser still works without it.
        problems = coroutineScope {
            blockers.map { (name, folder, id) -> async { runCatching { install(extensions, folder, id) }.exceptionOrNull()?.let { ExtensionCheck.reason(context, name, folder, it) } } }.awaitAll().filterNotNull()
        }
    }

    /** Installs an extension packed into the app, and lets it work in private tabs (all tabs here are private). */
    private suspend fun install(extensions: WebExtensionController, folder: String, id: String) =
        extensions.setAllowedInPrivateBrowsing(extensions.ensureBuiltIn("resource://android/assets/extensions/$folder/", id).await(), true).await()

    /** No remote debugging, no saved passwords, no Google Safe Browsing lookups, strict tracking protection, and no way from web pages to the home network. */
    private fun settings() = GeckoRuntimeSettings.Builder()
        .remoteDebuggingEnabled(false)
        .consoleOutput(false)
        .loginAutofillEnabled(false)
        .aboutConfigEnabled(false)
        .setLnaEnabled(true) // web pages may not reach into the home network
        .setLnaBlocking(true)
        .contentBlocking(
            ContentBlocking.Settings.Builder()
                .antiTracking(ContentBlocking.AntiTracking.STRICT)
                .safeBrowsing(ContentBlocking.SafeBrowsing.NONE)
                .build(),
        )
        .build()
}

/** Waits for a GeckoView result without blocking the thread; a result that comes back empty is an error. */
suspend fun <T : Any> GeckoResult<T>.await(): T = suspendCancellableCoroutine { waiting ->
    accept(
        { value -> value?.let(waiting::resume) ?: waiting.resumeWithException(IllegalStateException("Browser gave no result")) },
        { waiting.resumeWithException(it ?: IllegalStateException("Browser error")) },
    )
}
