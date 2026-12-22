package app.localchat.core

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
