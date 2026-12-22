package app.localchat

import org.json.JSONObject
import java.io.Serializable

/**
 * The five kinds of tool a project names, each a list of names or ids: skills, add-ons, MCP
 * connectors, MCP servers of a model and knowledge collections. A project has two: the tools it
 * attaches (always on) and its limit (only these may be used; empty means no limit).
 */
data class ToolLists(
    val skills: List<String> = emptyList(),
    val addons: List<String> = emptyList(),
    val connectors: List<String> = emptyList(),
    val mcpServers: List<String> = emptyList(),
    val collections: List<String> = emptyList(),
) : Serializable {
    val count get() = kinds.sumOf { this[it].size }

    operator fun get(kind: ToolKind) = when (kind) {
        ToolKind.SKILLS -> skills
        ToolKind.ADDONS -> addons
        ToolKind.CONNECTORS -> connectors
        ToolKind.MCP_SERVERS -> mcpServers
        ToolKind.COLLECTIONS -> collections
    }

    fun with(kind: ToolKind, names: List<String>) = when (kind) {
        ToolKind.SKILLS -> copy(skills = names)
        ToolKind.ADDONS -> copy(addons = names)
        ToolKind.CONNECTORS -> copy(connectors = names)
        ToolKind.MCP_SERVERS -> copy(mcpServers = names)
        ToolKind.COLLECTIONS -> copy(collections = names)
    }

    /** What is attached here but left out of a [limit] that has entries: the server refuses a project like that. */
    fun outside(limit: ToolLists) = kinds.flatMap { kind -> this[kind].filter { limit[kind].isNotEmpty() && it !in limit[kind] } }

    fun json(): JSONObject = JSONObject().also { json -> kinds.forEach { json.put(it.key, Json.array(this[it])) } }

    companion object {
        val kinds = ToolKind.entries

        fun of(json: JSONObject?) = kinds.fold(ToolLists()) { lists, kind -> lists.with(kind, Json.strings(json?.optJSONArray(kind.key))) }
    }
}

/** One kind of tool: its key on the server and its name for people. */
enum class ToolKind(val key: String, val title: String) {
    COLLECTIONS("collections", "Knowledge collections"),
    SKILLS("skills", "Skills"),
    ADDONS("addons", "Add-ons"),
    CONNECTORS("connectors", "MCP connectors"),
    MCP_SERVERS("mcp_servers", "MCP servers of a model"),
}

/**
 * One of the person's projects: a folder on the server (Projects/[slug]) with files, memory, tool
 * choices, agents and chats. [status] is active, archived or broken ([error] says why). [attachedBlocked]
 * and [skillsBlocked] are set while someone else may write the folder, so its attached tools and its own
 * skills are ignored. One that somebody shares names its [owner]; its [id] then only reads it.
 */
data class Project(
    val id: String,
    val name: String,
    val description: String = "",
    val slug: String = "",
    val status: String = ACTIVE,
    val error: String = "",
    val updated: String = "",
    val chatCount: Int = 0,
    val agentCount: Int = 0,
    val limit: ToolLists = ToolLists(),
    val attached: ToolLists = ToolLists(),
    val attachedBlocked: Boolean = false,
    val skillsBlocked: Boolean = false,
    val owner: String = "",
) : Serializable {
    /** The folder of its files, among the person's files on the server. */
    val files get() = "/Projects/$slug/files"
    val active get() = status == ACTIVE
    val archived get() = status == ARCHIVED
    val broken get() = status == BROKEN

    companion object {
        const val ACTIVE = "active"
        const val ARCHIVED = "archived"
        const val BROKEN = "broken"
    }
}

/** An agent made in a project: it works only in that project's files and memory; [unavailable] while it can't start. */
data class ProjectAgent(
    val id: String,
    val name: String,
    val description: String,
    val model: String,
    val unavailable: Boolean,
    val canEdit: Boolean,
    val remembers: Boolean,
)

/** A project's memory: the index every chat reads, and the topic files read when needed. */
data class ProjectMemory(val index: String = "", val files: List<MemoryFile> = emptyList())

data class MemoryFile(val name: String, val size: Long, val modified: String)

/** Something installed that a project can name: [value] is what the server matches, [label] what people read; not [usable] while switched off. */
data class ToolChoice(val value: String, val label: String, val usable: Boolean = true)

/** Something that runs by itself with an agent of a project; [key] is what [Automation.key] is, and [steps] tells one that has several. */
data class ProjectAutomation(val key: String, val name: String, val on: Boolean, val agent: String = "", val next: String = "", val steps: Boolean = false)

/** A prompt that a chat of a project repeats. */
data class ProjectLoop(val id: String, val chat: String, val chatTitle: String, val prompt: String, val state: String)

data class ProjectWork(val automations: List<ProjectAutomation>, val loops: List<ProjectLoop>)

/** A chat app in which [agent] of a project answers. */
data class ProjectConnection(val id: String, val name: String, val kind: String, val agent: String, val on: Boolean)

/** The person's projects on the server (/api/chats/projects). */
object Projects {
    private const val BASE = "/api/chats/projects"

    /** The longest memory file the server takes, in bytes. */
    const val MEMORY_MAX = 16 * 1024

    /** The most other projects a chat can pull in. */
    const val PULL_MAX = 8

    private val memoryName = Regex("[a-z0-9._-]{1,64}\\.md")

    /** Whether [name] is a memory file name the server takes: lowercase letters, digits, dots, dashes and underscores, ending in .md. */
    fun validMemoryName(name: String) = memoryName.matches(name)

    /** True when [error] says projects are switched off on the server (or for this person). */
    fun isOff(error: Throwable) = error is ServerError && (error.code == 403 || (error.code == 409 && error.type == "projects_off"))

    private fun path(id: String, rest: String = "") = Api.path(BASE, id) + rest

    suspend fun list(config: ServerConfig) = Json.objects(JSONObject(Api.get(config, BASE)).optJSONArray("projects")).map(::project)

    suspend fun get(config: ServerConfig, id: String) = project(JSONObject(Api.get(config, path(id))))

    suspend fun create(config: ServerConfig, name: String, description: String, limit: ToolLists, attached: ToolLists) =
        project(JSONObject(Api.post(config, BASE, body(name, description, limit, attached))))

    suspend fun update(config: ServerConfig, id: String, name: String, description: String, limit: ToolLists, attached: ToolLists) =
        project(JSONObject(Api.patch(config, path(id), body(name, description, limit, attached))))

    /** Its folder goes to the server's Trash; its agents stop working; its chats lose it. */
    suspend fun delete(config: ServerConfig, id: String) = Api.delete(config, path(id))

    suspend fun archive(config: ServerConfig, id: String) = Api.post(config, path(id, "/archive"))

    suspend fun restore(config: ServerConfig, id: String) = Api.post(config, path(id, "/restore"))

    suspend fun chats(config: ServerConfig, id: String) = Chats.inProject(config, id)

    suspend fun agents(config: ServerConfig, id: String) = Json.objects(JSONObject(Api.get(config, path(id, "/agents"))).optJSONArray("agents")).map {
        ProjectAgent(
            it.getString("id"), it.optString("name"), it.optString("description"), it.optString("model"),
            it.optBoolean("unavailable"), it.optString("files_mode") == "write", it.optBoolean("memory_write"),
        )
    }

    /** The projects others share with the person, by a reference that only reads them; none on a server that doesn't have this. */
    suspend fun shared(config: ServerConfig) = optional(emptyList()) {
        Json.objects(JSONObject(Api.get(config, "$BASE/shared")).optJSONArray("projects")).map {
            Project(it.getString("ref"), it.optString("name"), it.optString("description"), status = it.optString("status", Project.ACTIVE), error = it.optString("error"), owner = it.optString("owner_name").ifBlank { "someone" })
        }
    }

    suspend fun sharedMemory(config: ServerConfig, ref: String) = memory(JSONObject(Api.get(config, Api.path("$BASE/shared", ref) + "/memory")))

    /** What runs by itself in the project; no automations for a person who may not use them. */
    suspend fun work(config: ServerConfig, id: String): ProjectWork {
        val triggers = optional(JSONObject()) { JSONObject(Api.get(config, path(id, "/triggers"))) }
        val loops = JSONObject(Api.get(config, path(id, "/loops"))).optJSONArray("loops")
        return work(triggers, Json.objects(loops))
    }

    /** A workflow that a trigger starts is one automation with it. */
    fun work(triggers: JSONObject, loops: List<JSONObject>): ProjectWork {
        val flows = Json.objects(triggers.optJSONArray("workflows"))
        val own = Json.objects(triggers.optJSONArray("triggers")).filterNot { it.optBoolean("proposed") }.map { trigger ->
            ProjectAutomation(trigger.getString("id"), trigger.optString("name"), trigger.optBoolean("enabled"), trigger.optString("agent_name"), trigger.optString("next"), flows.any { it.optString("trigger_id") == trigger.getString("id") })
        }
        val known = own.map(ProjectAutomation::key)
        val rest = flows.filter { it.optString("trigger_id") !in known }.map { ProjectAutomation(it.optString("trigger_id").ifEmpty { it.getString("id") }, it.optString("name"), it.optBoolean("enabled"), steps = true) }
        return ProjectWork(own + rest, loops.map { ProjectLoop(it.getString("id"), it.optString("chat_id"), it.optString("chat_title"), it.optString("prompt"), it.optString("state")) })
    }

    suspend fun connections(config: ServerConfig, id: String) = Json.objects(JSONObject(Api.get(config, path(id, "/connections"))).optJSONArray("connections")).map {
        ProjectConnection(it.getString("id"), it.optString("name"), it.optString("kind"), it.optString("agent_name"), it.optBoolean("enabled"))
    }

    /** How many triggers the project's agents have; they stop when it is deleted. */
    suspend fun triggerCount(config: ServerConfig, id: String) = JSONObject(Api.get(config, path(id, "/triggers"))).optJSONArray("triggers")?.length() ?: 0

    suspend fun memory(config: ServerConfig, id: String) = memory(JSONObject(Api.get(config, path(id, "/memory"))))

    private fun memory(json: JSONObject) =
        ProjectMemory(json.optString("index"), Json.objects(json.optJSONArray("files")).map { MemoryFile(it.getString("name"), it.optLong("size"), it.optString("modified")) })

    /** One memory file's text, read through the person's files (the memory call lists names only). */
    suspend fun memoryText(config: ServerConfig, project: Project, file: String) =
        Chats.file(config, "/Projects/${project.slug}/memory/$file").decodeToString()

    /**
     * Saves [text] as memory [file], which was [before] when the person began to edit it ("" when new).
     * Chats write to these files too, and the server just replaces them, so it is read again first: a
     * file that changed meanwhile isn't overwritten.
     */
    suspend fun saveMemory(config: ServerConfig, project: Project, file: String, before: String, text: String) {
        check(text.encodeToByteArray().size <= MEMORY_MAX) { "$file is too large: a memory file holds at most 16 KB." }
        val now = if (file == INDEX) memory(config, project.id).index else optional("") { memoryText(config, project, file) }
        check(now == before) { "$file changed on the server while you were editing, so nothing was saved. Copy your text, go back, and open the file again." }
        Api.put(config, path(project.id, "/memory/") + Api.encode(file), JSONObject().put("content", text).toString())
    }

    /** The memory file every chat of a project reads. */
    const val INDEX = "index.md"

    /** Puts a chat in [projectId], or takes it out of its project when empty. The chat must be idle. */
    suspend fun move(config: ServerConfig, chat: String, projectId: String) =
        Api.put(config, Chats.path(chat, "/project"), JSONObject().put("project_id", projectId).toString())

    /** The other projects [chat] reads from (read only), replacing the earlier list. */
    suspend fun pull(config: ServerConfig, chat: String, projectIds: List<String>) =
        Api.put(config, Chats.path(chat, "/projects"), JSONObject().put("project_ids", Json.array(projectIds)).toString())

    /** Saves an agent again as it is, which connects it to its project's folders again. */
    suspend fun reconnect(config: ServerConfig, agent: String) =
        Api.put(config, Api.path("/api/chats/agents", agent), Api.get(config, Api.path("/api/chats/agents", agent)))

    /**
     * What is installed that a project can name, by kind; a kind that couldn't be read is left out, so
     * its entries are neither offered nor marked missing. MCP servers come from the chat [models]' own settings.
     */
    suspend fun choices(config: ServerConfig, models: List<String>): Map<ToolKind, List<ToolChoice>> {
        val tools = runCatching { JSONObject(Api.get(config, "/api/chats/draft/tools")) }.getOrNull()
        return listOfNotNull(
            runCatching {
                ToolKind.SKILLS to Json.objects(JSONObject(Api.get(config, "/api/chats/skills")).optJSONArray("skills"))
                    .filter { it.optString("shadowed").isEmpty() && !it.optBoolean("invalid") }
                    .map { ToolChoice(it.getString("name"), it.getString("name"), !it.optBoolean("locked")) }
            }.getOrNull(),
            tools?.let { json -> ToolKind.ADDONS to Json.objects(json.optJSONArray("addons")).map { ToolChoice(it.getString("id"), it.optString("title").ifBlank { it.getString("id") }) } },
            tools?.let { json -> ToolKind.CONNECTORS to Json.objects(json.optJSONArray("connectors")).map { ToolChoice(it.getString("id"), it.optString("name").ifBlank { it.getString("id") }, it.optBoolean("usable", true)) } },
            runCatching { ToolKind.COLLECTIONS to Knowledge.collections(config).map { ToolChoice(it, it) } }.getOrNull(),
            runCatching {
                ToolKind.MCP_SERVERS to models.take(MAX_MODELS).flatMap { model ->
                    Json.objects(JSONObject(Api.get(config, Api.path("/v1/mcp/servers", model))).optJSONArray("servers")).map { it.getString("name") }
                }.distinct().map { ToolChoice(it, it) }
            }.getOrNull(),
        ).associate { (kind, list) -> kind to list.distinctBy(ToolChoice::value).sortedBy { it.label.lowercase() } }
    }

    /** The most models whose MCP servers are read for [choices]. */
    private const val MAX_MODELS = 24

    private fun body(name: String, description: String, limit: ToolLists, attached: ToolLists) = JSONObject()
        .put("name", name.trim())
        .put("description", description.trim())
        .put("defaults", limit.json())
        .put("attached", attached.json())
        .toString()

    private fun project(json: JSONObject) = Project(
        id = json.getString("id"),
        name = json.optString("name"),
        description = json.optString("description"),
        slug = json.optString("slug"),
        status = json.optString("status", Project.ACTIVE),
        error = json.optString("error"),
        updated = json.optString("updated"),
        chatCount = json.optInt("chat_count"),
        agentCount = json.optInt("agent_count"),
        limit = ToolLists.of(json.optJSONObject("defaults")),
        attached = ToolLists.of(json.optJSONObject("attached")),
        attachedBlocked = json.optBoolean("attached_blocked"),
        skillsBlocked = json.optBoolean("skills_blocked"),
    )
}
