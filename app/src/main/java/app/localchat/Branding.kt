package app.localchat

import org.json.JSONObject

/**
 * How the server presents itself, as its administrator set it in LocalAI: name, tagline, logo
 * (the image file's bytes) and accent colours ("#rrggbb", empty for LocalAI's own theme).
 */
class Branding(
    val name: String = "LocalAI",
    val tagline: String = "",
    val logo: ByteArray? = null,
    val accentLight: String = "",
    val accentDark: String = "",
)

/** The server's branding (/api/branding, the same the web interface uses). */
object Brandings {
    suspend fun load(config: ServerConfig): Branding {
        val json = JSONObject(Api.get(config, "/api/branding"))
        return Branding(
            name = json.optString("instance_name").ifBlank { "LocalAI" },
            tagline = json.optString("instance_tagline"),
            logo = logoPath(json.optString("logo_url"))?.let { runCatching { Api.bytes(config, it) }.getOrNull() },
            accentLight = json.optString("accent_light"),
            accentDark = json.optString("accent_dark"),
        )
    }

    /** The logo's address on this server; a logo hosted anywhere else is never fetched. */
    fun logoPath(url: String): String? = url.takeIf { it.startsWith("/") && !it.startsWith("//") }
}
