package app.localchat.browser

import android.content.Context
import app.localchat.core.text
import org.json.JSONArray
import org.json.JSONObject
import org.mozilla.geckoview.WebExtension

/**
 * Explains why a packed extension failed to load. Firefox's engine reports only a short message
 * ("Extension is invalid"), so the app also checks the packed files the way the engine reads them.
 */
object ExtensionCheck {

    /** "<name> couldn't load: <what the app found>. Engine said: <its message>". */
    fun reason(context: Context, name: String, folder: String, error: Throwable): String =
        listOfNotNull("$name couldn't load", packing(context, "extensions/$folder"), "Engine said: ${engineText(error)}").joinToString(". ")

    /** The first problem in the packed files, or null when they look right. */
    fun packing(context: Context, dir: String): String? = runCatching {
        val files = context.assets.list(dir).orEmpty().toSet()
        if ("manifest.json" !in files) return "manifest.json is missing from the app"
        val manifest = JSONObject(context.assets.open("$dir/manifest.json").bufferedReader().use { it.readText() })
        val locale = manifest.text("default_locale")
        when {
            locale.isNotEmpty() && "_locales" !in files -> "its _locales folder is missing from the app"
            locale.isNotEmpty() && "messages.json" !in context.assets.list("$dir/_locales/$locale").orEmpty() -> "_locales/$locale/messages.json is missing from the app"
            else -> missingScript(context, dir, manifest)?.let { "$it is missing from the app" }
        }
    }.getOrElse { "its manifest.json can't be read (${it.message})" }

    /** A background script the manifest names but the app doesn't contain. */
    private fun missingScript(context: Context, dir: String, manifest: JSONObject): String? {
        val scripts = manifest.optJSONObject("background")?.optJSONArray("scripts") ?: return null
        return (0 until scripts.length()).map { scripts.getString(it) }.firstOrNull { path ->
            runCatching { context.assets.open("$dir/$path").close() }.isFailure
        }
    }

    private fun engineText(error: Throwable) = when (error) {
        is WebExtension.InstallException -> "install error ${error.code}"
        else -> error.message ?: error.javaClass.simpleName
    }
}
