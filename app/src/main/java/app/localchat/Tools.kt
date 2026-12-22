package app.localchat

import org.json.JSONObject

/** What a switch in a chat turns off: a group of built-in tools, an add-on, an MCP server or connector, or a skill. */
enum class SwitchKind { BUILTIN, ADDON, MCP, SKILL }

/**
 * One thing a chat can use, with its switch. [id] is what the server calls it; [optIn] when it is off
 * until switched on; [usable] false when it can't work now ([detail] says why); [locked] when the
 * chat's project keeps it on.
 */
data class Switch(
    val kind: SwitchKind,
    val id: String,
    val title: String,
    val detail: String = "",
    val on: Boolean = true,
    val optIn: Boolean = false,
    val usable: Boolean = true,
    val locked: Boolean = false,
)

/**
 * What a chat has switched off, as LocalAI keeps it: whole lists of names. A null list was never
 * touched, so the server's (or the project's) own choice stands. [builtinsOn] are the opt-in groups that are on.
 */
data class Switches(
    val builtinsOff: List<String>? = null,
    val builtinsOn: List<String>? = null,
    val addonsOff: List<String>? = null,
    val mcpOff: List<String>? = null,
    val skillsOff: List<String>? = null,
) {
    val untouched get() = lists.values.all { it == null }

    private val lists get() = linkedMapOf("builtins_off" to builtinsOff, "builtins_on" to builtinsOn, "addons_off" to addonsOff, "mcp_off" to mcpOff, "skills_off" to skillsOff)

    fun json(): JSONObject = JSONObject().also { json -> lists.forEach { (key, names) -> names?.let { json.put(key, Json.array(it)) } } }

    /** As the server's draft calls take them, each starting with "&". */
    fun query() = lists.filter { (key, names) -> key != "skills_off" && !names.isNullOrEmpty() }
        .map { (key, names) -> "&$key=" + Api.encode(names!!.joinToString(",")) }.joinToString("")

    /** [rows] as they stand with these switches. */
    fun applied(rows: List<Switch>) = rows.map { row ->
        val on = when (row.kind) {
            SwitchKind.BUILTIN -> if (row.optIn) builtinsOn?.contains(row.id) else builtinsOff?.let { row.id !in it }
            SwitchKind.ADDON -> addonsOff?.let { row.id !in it }
            SwitchKind.MCP -> mcpOff?.let { row.id !in it }
            SwitchKind.SKILL -> skillsOff?.let { row.id !in it }
        }
        row.copy(on = row.locked || (on ?: row.on))
    }

    /** These switches with the lists of [kind] as [rows] now stand. */
    fun with(kind: SwitchKind, rows: List<Switch>): Switches {
        val off = rows.filter { it.kind == kind && !it.on && !it.optIn }.map(Switch::id).sorted()
        return when (kind) {
            SwitchKind.BUILTIN -> copy(builtinsOff = off, builtinsOn = rows.filter { it.kind == kind && it.on && it.optIn }.map(Switch::id).sorted())
            SwitchKind.ADDON -> copy(addonsOff = off)
            SwitchKind.MCP -> copy(mcpOff = off)
            SwitchKind.SKILL -> copy(skillsOff = off)
        }
    }

    /** Only the names [rows] has: the server refuses a new chat that names something it doesn't know. */
    fun known(rows: List<Switch>): Switches {
        val ids = rows.groupBy(Switch::kind, Switch::id)
        fun List<String>?.of(kind: SwitchKind) = this?.filter { it in ids[kind].orEmpty() }
        return Switches(
            builtinsOff.of(SwitchKind.BUILTIN), builtinsOn.of(SwitchKind.BUILTIN),
            addonsOff.of(SwitchKind.ADDON), mcpOff.of(SwitchKind.MCP), skillsOff.of(SwitchKind.SKILL),
        )
    }

    companion object {
        fun of(json: JSONObject?) = Switches().let { none ->
            if (json == null) none else none.lists.keys.map { key -> json.optJSONArray(key)?.let(Json::strings) }.let { (off, on, addons, mcp, skills) -> Switches(off, on, addons, mcp, skills) }
        }
    }
}

/** Whose tools are asked about: the chat [id], or (null) a new chat with [model] or agent [agentId] and [switches] chosen so far. */
data class ToolsOf(val id: String?, val model: String = "", val agentId: String = "", val switches: Switches = Switches())

/** Where a chat's words can go: [level] is local, tools, remote or unknown; [reasons] say why, the deciding one first. */
data class Reach(val level: String, val reasons: List<String> = emptyList()) {
    val title
        get() = when (level) {
            "local" -> "Stays on your server"
            "tools" -> "Tools reach outside"
            "remote" -> "Leaves your server"
            else -> "Not known where words go"
        }
    val detail
        get() = when (level) {
            "local" -> "Everything in this chat stays on your LocalAI server."
            "tools" -> "The model runs on your server, but some tools send words to other services."
            "remote" -> "Messages go to a service outside your server. Treat them as shared."
            else -> "The server didn't say. Treat messages as shared."
        }
}

/** What a chat can use, and its switches (/api/chats/{id}/tools and its neighbours). A change applies from the next reply. */
object Tools {
    /** The opt-in group that lets a chat hand tasks to saved agents. */
    const val SAVED_AGENTS = "saved_agents"

    private const val BASE = "/api/chats"

    /** Everything the chat can use, with [attached] (its project's tools) on and locked, as the server applies them. */
    suspend fun of(config: ServerConfig, chat: ToolsOf, attached: ToolLists = ToolLists()): List<Switch> {
        val panel = JSONObject(Api.get(config, if (chat.id != null) Chats.path(chat.id, "/tools") else draft("tools", chat)))
        val rows = panel(panel) + skills(config, chat.id)
        return lock(if (chat.id == null) chat.switches.applied(rows) else rows, attached)
    }

    /** The skills of [chat] (null: a new one) that would run when called by name. */
    suspend fun skills(config: ServerConfig, chat: String?): List<Switch> =
        Json.objects(JSONObject(Api.get(config, "$BASE/skills" + chat?.let { "?chat=" + Api.encode(it) }.orEmpty())).optJSONArray("skills"))
            .filter { it.optString("shadowed").isEmpty() && it.optString("invalid").isEmpty() }
            .map { Switch(SwitchKind.SKILL, it.optString("id").ifEmpty { it.getString("name") }, it.getString("name"), it.optString("description"), on = it.optBoolean("enabled", true), locked = it.optBoolean("locked")) }

    /** Saves the switches of [kind] in chat [id] as [rows] stand. */
    suspend fun save(config: ServerConfig, id: String, kind: SwitchKind, rows: List<Switch>) {
        val switches = Switches().with(kind, rows)
        val (path, body) = when (kind) {
            SwitchKind.BUILTIN -> "/builtins" to JSONObject().put("off", Json.array(switches.builtinsOff.orEmpty()))
                .also { body -> if (rows.any { it.kind == kind && it.optIn }) body.put("on", Json.array(switches.builtinsOn.orEmpty())) }
            SwitchKind.ADDON -> "/addons" to JSONObject().put("off", Json.array(switches.addonsOff.orEmpty()))
            SwitchKind.MCP -> "/mcp" to JSONObject().put("off", Json.array(switches.mcpOff.orEmpty()))
            SwitchKind.SKILL -> "/skills" to JSONObject().put("off", Json.array(switches.skillsOff.orEmpty()))
        }
        Api.put(config, Chats.path(id, path), body.toString())
    }

    /** Where the chat's words can go; "unknown" when the server gives no answer, never "local". */
    suspend fun reach(config: ServerConfig, chat: ToolsOf): Reach = JSONObject(Api.get(config, if (chat.id != null) Chats.path(chat.id, "/reach") else draft("reach", chat))).let { json ->
        Reach(json.optString("level").ifEmpty { "unknown" }, Json.objects(json.optJSONArray("reasons")).map(::reason))
    }

    private fun draft(what: String, chat: ToolsOf) =
        "$BASE/draft/$what?model=" + Api.encode(chat.model) + chat.agentId.takeIf(String::isNotEmpty)?.let { "&agent_id=" + Api.encode(it) }.orEmpty() + chat.switches.query()

    /** The rows of the server's tools panel: built-in groups, then add-ons, the model's MCP servers and the person's connectors. */
    fun panel(json: JSONObject): List<Switch> {
        val off = Json.strings(json.optJSONArray("off")).toSet()
        val rows = Json.objects(json.optJSONArray("builtins")).map {
            Switch(
                SwitchKind.BUILTIN, it.getString("group"), it.optString("title").ifBlank { it.getString("group") },
                it.reasonOr(it.optString("description")), on = !it.optBoolean("off"), optIn = it.optBoolean("opt_in"), usable = it.optBoolean("usable", true),
            )
        } + Json.objects(json.optJSONArray("addons")).map {
            val needs = "Needs a connection: set it up on LocalAI's web page.".takeIf { _ -> it.optBoolean("needs_connection") }
            Switch(
                SwitchKind.ADDON, it.getString("id"), it.optString("title").ifBlank { it.getString("id") },
                needs ?: it.optString("description").ifBlank { "${it.optInt("tools")} tools" }, on = !it.optBoolean("off"),
            )
        } + Json.objects(json.optJSONArray("servers")).map {
            Switch(SwitchKind.MCP, it.getString("name"), it.getString("name"), it.reasonOr("MCP server of the model"), on = it.getString("name") !in off, usable = it.optBoolean("usable", true))
        } + Json.objects(json.optJSONArray("connectors")).map {
            val id = "connector:" + it.getString("id")
            Switch(SwitchKind.MCP, id, it.optString("name").ifBlank { it.getString("id") }, it.reasonOr("Your MCP connector"), on = id !in off, usable = it.optBoolean("usable", true))
        }
        // One switched off that this model doesn't have stays listed, so saving the switches never turns it on unseen.
        return rows + (off - rows.map(Switch::id).toSet()).map { Switch(SwitchKind.MCP, it, it.removePrefix("connector:"), "Not available with this model", on = false, usable = false) }
    }

    private fun JSONObject.reasonOr(text: String) = if (optBoolean("usable", true)) text else optString("reason").ifBlank { "Not available now" }

    /** What the project attaches is on, whatever the switch says. */
    private fun lock(rows: List<Switch>, attached: ToolLists): List<Switch> {
        val connectors = attached.connectors.map { "connector:" + it.removePrefix("connector:") }
        return rows.map { row ->
            val held = when (row.kind) {
                SwitchKind.BUILTIN -> false
                SwitchKind.ADDON -> row.id in attached.addons
                SwitchKind.MCP -> row.id in attached.mcpServers || row.id in connectors
                SwitchKind.SKILL -> row.title in attached.skills || row.id.startsWith("project:")
            }
            if (held) row.copy(on = true, locked = true) else row
        }
    }

    /** One of the server's facts about where words go, for people. */
    private fun reason(json: JSONObject): String {
        val name = json.optString("title").ifBlank { json.optString("subject") }
        return when (val code = json.optString("code")) {
            "model_local" -> "The model runs on this server"
            "model_proxy", "model_external" -> "$name runs outside this server"
            "model_unknown", "model_too_deep" -> "It isn't known where $name runs"
            "model_tools" -> "The model has tools of its own"
            "web" -> "Web search sends its queries out"
            "shell_host", "shell_network", "shell_rules", "shell_unenforced" -> "Commands can reach the network"
            "shell_offline" -> "Commands have no network"
            "addon" -> "$name can connect to other services"
            "mcp_server", "mcp_connector" -> "$name can send words to other services"
            "helper_model" -> "Another model it uses may be outside this server"
            "client_tools" -> "Media tools may use a model outside this server"
            "saved_agents" -> "Saved agents run with their own model and tools"
            "admin_tools" -> "Server tools can download models"
            "no_tools" -> "No tools send words out"
            else -> name.ifBlank { code.replace('_', ' ') }
        }
    }
}
