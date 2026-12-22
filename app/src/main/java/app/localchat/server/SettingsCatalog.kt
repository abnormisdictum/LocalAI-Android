package app.localchat.server

import androidx.compose.runtime.key
import app.localchat.chat.Chats
import app.localchat.core.all
import app.localchat.core.tr
import app.localchat.knowledge.Knowledge
import kotlinx.coroutines.flow.filter

/** A section of the server settings: a key belongs to the first group with a prefix the key starts with. */
class SettingGroup(private val words: String, vararg val prefixes: String) {
    val title get() = tr(words)
}

/** How the server's settings are grouped and named; the [everyday] ones are all most people need. */
object SettingsCatalog {
    val groups = listOf(
        SettingGroup("Chats", "chats_", "incognito", "automations_", "client_jobs_", "open_responses_"),
        SettingGroup(
            "Models and memory", "watchdog_", "max_active_backends", "single_backend", "model_swap", "memory_reclaimer_",
            "force_eviction", "size_aware", "lru_eviction", "distributed_", "vram_", "context_size", "threads", "f16",
            "prompt_cache_", "max_concurrent_", "artifact_download_",
        ),
        SettingGroup("Knowledge", "collections_"),
        SettingGroup("Updates", "auto_upgrade_", "official_libraries", "prefer_development_", "autoload_"),
        SettingGroup("Storage cleanup", "reclaim_"),
        SettingGroup("Security", "cors", "csrf", "mcp_connectors_"),
        SettingGroup("Network sharing", "p2p_"),
        SettingGroup("Diagnostics", "debug", "enable_tracing", "tracing_", "enable_backend_logging"),
        SettingGroup("Other"),
    )

    /** Plain-language name and one line of help for each everyday setting. */
    private val everyday = mapOf(
        "chats_web_search" to ("Web search" to "Let chats look things up on the web."),
        "chats_web_fetch" to ("Read web pages" to "Let chats open links and read the page."),
        "max_active_backends" to ("Models loaded at once" to "How many models stay ready in memory together. 0 means no limit."),
        "model_swap" to ("Make room for new models" to "Unload a model when another one needs the memory."),
        "watchdog_idle_enabled" to ("Unload idle models" to "Free memory when a model hasn't been used for a while."),
        "watchdog_idle_timeout" to ("Idle time before unloading" to "For example 15m or 1h."),
        "collections_enabled" to ("Knowledge collections" to "Let chats and agents search your documents."),
        "auto_upgrade_backends" to ("Update engines automatically" to "Install new versions of model engines when they come out."),
        "auto_upgrade_addons" to ("Update add-ons automatically" to "Install new versions of add-ons when they come out."),
        "reclaim_models_enabled" to ("Remove unused models" to "Delete the least-used models when disk space runs low."),
        "reclaim_outputs_enabled" to ("Remove old generated files" to "Delete images and audio the server made, after a while."),
    )

    fun group(key: String) = groups.firstOrNull { group -> group.prefixes.any(key::startsWith) } ?: groups.last()

    fun name(key: String) = everyday[key]?.first?.let { tr(it) } ?: key.replace('_', ' ').replaceFirstChar(Char::uppercase)

    fun help(key: String) = everyday[key]?.second?.let { tr(it) }.orEmpty()

    /** The settings to show, by group in the order above: only the everyday ones unless [all]. */
    fun arrange(settings: List<Setting>, all: Boolean): List<Pair<SettingGroup, List<Setting>>> =
        settings.filter { all || it.key in everyday }.groupBy { group(it.key) }.toList().sortedBy { groups.indexOf(it.first) }
}
