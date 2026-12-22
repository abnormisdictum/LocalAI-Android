package app.localchat.core

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import app.localchat.ui.Choice
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import org.json.JSONObject

/**
 * Which address of a server with two is used now: the one at home when LocalAI answers there, else
 * the one from [ServerConfig.away]. Another network may have a stranger's device at the home address,
 * so it is asked a question first that carries no key; only a LocalAI is then used.
 */
object Route {
    private class Choice(val base: String, val at: Long)

    private val choices = ConcurrentHashMap<Pair<String, String>, Choice>()
    private val watching = AtomicBoolean()

    /** The address to use for [config] as far as known now, without asking. */
    fun now(config: ServerConfig): String = (choices[key(config)]?.base ?: config.baseUrl).trim().trimEnd('/')

    /** The address to use for [config], found out first when that isn't known. It waits for the network. */
    fun choose(config: ServerConfig): String {
        if (config.away.isBlank()) return now(config)
        val known = choices[key(config)]
        // The way home stands until the network changes or a request fails; away, home is asked for again now and then.
        if (known == null || known.base == config.away && System.nanoTime() - known.at > AGAIN_NS) {
            choices[key(config)] = Choice(if (isLocalAI(config.baseUrl.trim().trimEnd('/'))) config.baseUrl else config.away, System.nanoTime())
        }
        return now(config)
    }

    /** Address [failed] can't be reached now: the other one, when there is another. */
    fun other(config: ServerConfig, failed: String): String? {
        if (config.away.isBlank()) return null
        choices.remove(key(config))
        return choose(config).takeIf { it != failed }
    }

    /** Asks anew from now on whenever the phone's network changes. */
    fun watch(context: Context) {
        if (watching.getAndSet(true)) return
        context.applicationContext.getSystemService(ConnectivityManager::class.java).registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) = choices.clear()
            override fun onLost(network: Network) = choices.clear()
        })
    }

    private fun key(config: ServerConfig) = config.baseUrl to config.away

    private fun isLocalAI(base: String): Boolean = runCatching {
        (URL("$base/api/branding").openConnection() as HttpURLConnection).run {
            instanceFollowRedirects = false
            useCaches = false
            connectTimeout = 1_500
            readTimeout = 3_000
            try { responseCode == 200 && JSONObject(inputStream.use { it.start(20_000) }.decodeToString()).has("instance_name") } finally { disconnect() }
        }
    }.getOrDefault(false)

    private const val AGAIN_NS = 5 * 60 * 1_000_000_000L
}
