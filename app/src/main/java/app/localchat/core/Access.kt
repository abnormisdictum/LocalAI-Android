package app.localchat.core

/**
 * What the signed-in user may do on this server: administrators may do everything; others only the
 * features in [granted]. Features in [off] are switched off on the server for everyone. [name] is what
 * the server calls them; "" when it doesn't say.
 */
data class Access(val admin: Boolean, val granted: Set<String> = emptySet(), val off: Set<String> = emptySet(), val signedIn: Boolean = false, val name: String = "") {

    fun can(feature: String) = feature !in off && (admin || feature in granted)

    companion object {
        /** Used until the server answers, and for servers too old to say: everything is shown. */
        val FULL = Access(admin = true)
    }
}
