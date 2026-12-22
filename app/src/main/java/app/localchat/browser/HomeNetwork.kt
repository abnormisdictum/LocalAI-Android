package app.localchat.browser

import java.net.Inet4Address
import java.net.InetAddress
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Tells addresses on this phone or its local network (a router, a camera, a VPN) from ones on the internet. */
object HomeNetwork {
    /** Whether [host], a name or an address, leads to the local network. A name nobody knows leads nowhere. */
    suspend fun has(host: String) = withContext(Dispatchers.IO) { runCatching { InetAddress.getAllByName(host).any(::local) }.getOrDefault(false) }

    fun local(address: InetAddress): Boolean {
        val bytes = address.address.map { it.toInt() and 0xff }
        return address.isLoopbackAddress || address.isAnyLocalAddress || address.isLinkLocalAddress || address.isSiteLocalAddress ||
            if (address is Inet4Address) bytes[0] == 0 || (bytes[0] == 100 && bytes[1] in 64..127) // shared by carriers and VPNs
            else bytes[0] and 0xfe == 0xfc // IPv6's private range
    }
}
