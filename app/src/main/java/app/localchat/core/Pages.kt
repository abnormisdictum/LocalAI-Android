package app.localchat.core

import java.net.URLDecoder

/**
 * Every kind of page the app has. [web] is where LocalAI's own web page shows the same, with {} for
 * each name in it, so a link from the server opens in the app and a page of the app can be opened on
 * the web; "" when the web has none. [needs] is the feature the person must be allowed to use, or
 * [ADMIN] for administrators only.
 */
enum class Place(val web: String = "", val needs: String = "") {
    CHAT("/app/chats/{}"), LIVE, INBOX, SEARCH, SETTINGS, SERVERS, SERVER, APPEARANCE, PHONE, BROWSER, PHONE_TOOLS, LICENSES,

    // Making things: the form of an order, what was made, looking into a picture or a recording, and one's own voices.
    MAKE, MADE, FIND(needs = "detection"), WHO(needs = "voice_recognition"), VOICES,

    // The other main places, which the side panel leads to.
    CREATE, LIBRARY, AGENTS("/app/agents", "agents"), MORE,

    FILES("/app/files"), FILE,
    KNOWLEDGE("/app/collections", "collections"), COLLECTION("/app/collections/{}", "collections"),
    RATINGS,
    SKILLS("/app/skills"), SKILL("/app/skills/edit/{}/{}"),
    PROJECTS("/app/projects"), PROJECT("/app/projects/{}"), SHARED_PROJECT("/app/projects/shared/{}"),
    AGENT("/app/agents/{}", "agents"),
    AUTOMATIONS("/app/automations", "triggers"), AUTOMATION("/app/automations/{}", "triggers"), WORKFLOW("/app/automations/workflows/{}", "triggers"), RUN(needs = "triggers"),

    API_KEYS("/app/account"), CONNECTIONS("/app/chats/connectors"), CONNECTION(needs = "connectors"), SENDERS(needs = "connectors"),
    ADDONS("/app/addons", "addons"), ADDON("/app/addons/{}", "addons"),

    // The server itself.
    OVERVIEW("/app/operate", ADMIN), UPDATES("/app/updates", ADMIN), SERVER_SETTINGS("/app/settings", ADMIN), CLUSTER("/app/nodes", ADMIN), NODE_LOG(needs = ADMIN),
    MODELS("/app/manage", ADMIN), MODEL(needs = ADMIN), ADD_MODEL("/app/models", ADMIN), ADD_BY_LINK(needs = ADMIN), FAR_SERVERS(needs = ADMIN),
    PEOPLE("/app/users", ADMIN), PERSON(needs = ADMIN), INVITE(needs = ADMIN), USAGE("/app/usage"), REQUEST("/app/traces/{}", ADMIN),
    PRIVACY(needs = ADMIN), ROUTER(needs = ADMIN), TRAIN(needs = "fine_tuning"), TRAINING(needs = "fine_tuning"), SHRINK(needs = "quantization"),
    ;

    /** Whether someone with [access] may open it. */
    fun opensFor(access: Access) = when (needs) {
        "" -> true
        ADMIN -> access.admin
        else -> access.can(needs)
    }
}

private const val ADMIN = "admin"

/** One page: its kind, and the [names] of what it shows (such as the id of a project). One whose first name is empty is the form of a new one. */
data class Page(val place: Place, val names: List<String> = emptyList()) {
    constructor(place: Place, vararg names: String) : this(place, names.toList())

    /** What it shows, "" when it is a page of its own. */
    val name get() = names.firstOrNull().orEmpty()

    /** Whether it is the form of something that isn't there yet: Back never returns to it. */
    val isNew get() = names.isNotEmpty() && name.isEmpty()

    /** Its address on LocalAI's web page, null when the web doesn't have it. */
    val web: String? get() = place.web.takeIf { it.isNotEmpty() && it.split("{}").size - 1 == names.size }
        ?.let { pattern -> names.fold(pattern) { address, name -> address.replaceFirst("{}", Http.encode(name)) } }

    /** As text, for Android to keep while the app is away; [read] makes it a page again. */
    fun write() = Http.path(place.name, *names.toTypedArray())

    companion object {
        /** The page [text] was written from; null when this version of the app doesn't have it. */
        fun read(text: String): Page? {
            val parts = text.split("/").map(::decode)
            return Place.entries.find { it.name == parts.first() }?.let { Page(it, parts.drop(1)) }
        }

        /** The page a [link] of LocalAI's web page is about; null when the app has none for it, or it isn't such a link. */
        fun ofWeb(link: String): Page? {
            val path = ownPath(link)?.substringBefore('?')?.substringBefore('#')?.trimEnd('/') ?: return null
            val parts = OLD_NAMES.entries.fold(path) { now, (old, new) -> if (now == old || now.startsWith("$old/")) new + now.removePrefix(old) else now }.split("/")
            if (parts.any { it in NO_NAMES }) return null
            return Place.entries.filter { it.web.isNotEmpty() }.sortedBy { it.web.count { mark -> mark == '{' } }.firstNotNullOfOrNull { place ->
                val pattern = place.web.split("/")
                val fits = pattern.size == parts.size && pattern.zip(parts).all { (wanted, part) -> if (wanted == "{}") part.isNotEmpty() else wanted == part }
                if (fits) Page(place, pattern.zip(parts).filter { it.first == "{}" }.map { decode(it.second) }) else null
            }
        }

        /** Where LocalAI's pages were before, which older items of the inbox still link to. */
        private val OLD_NAMES = mapOf("/app/triggers" to "/app/automations", "/app/chats/triggers" to "/app/automations", "/app/chats/agents" to "/app/agents", "/app/chats/skills" to "/app/skills", "/app/mcp-connectors" to "/app/chats/connectors")

        /** Parts of an address that name no thing: ways out of a folder, and pages of the web that the app has none for. */
        private val NO_NAMES = setOf(".", "..", "new", "all", "proposals", "conversion")

        private fun decode(text: String) = runCatching { URLDecoder.decode(text.replace("+", "%2B"), "UTF-8") }.getOrDefault(text)
    }
}

/**
 * The way from the chat to the page that is shown, which Back walks. The chat is always its start,
 * and never empty of it; a main place comes right after it.
 */
data class Trail(val pages: List<Page> = listOf(HOME)) {
    val here get() = pages.last()

    /** The way with [next] at its end; going to a page that is on it already returns there. */
    fun to(next: Page): Trail = when {
        next.place == Place.CHAT -> Trail()
        next.place in MAIN -> Trail(listOf(HOME, next))
        else -> Trail(pages.takeWhile { it != next }.filterNot(Page::isNew) + next)
    }

    /** The page before this one; null at the start. */
    fun back(): Trail? = if (pages.size > 1) Trail(pages.dropLast(1)) else null

    /** The way as far as someone with [access] may go. */
    fun allowed(access: Access) = Trail(pages.takeWhile { it.place.opensFor(access) })

    fun write() = pages.joinToString("\n", transform = Page::write)

    companion object {
        val HOME = Page(Place.CHAT)
        val MAIN = listOf(Place.CHAT, Place.CREATE, Place.LIBRARY, Place.AGENTS, Place.MORE)

        fun read(text: String) = Trail(listOf(HOME) + text.lines().drop(1).mapNotNull(Page::read))
    }
}

/** The full address of [link], a page of the web interface on the server itself; null when it is anything else. */
fun Http.webPage(link: String): String? = ownPath(link)?.takeIf { it.startsWith("/app/") }?.let { url(it).toString() }
