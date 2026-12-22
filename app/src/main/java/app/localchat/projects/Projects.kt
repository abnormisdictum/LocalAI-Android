package app.localchat.projects

import app.localchat.chat.Chats
import app.localchat.core.Http
import app.localchat.core.ServerError
import app.localchat.core.objects
import app.localchat.core.optional
import app.localchat.core.text
import app.localchat.core.texts
import app.localchat.core.tr
import app.localchat.knowledge.Knowledge
import app.localchat.skills.Skills
import java.io.Serializable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import org.json.JSONArray
import org.json.JSONObject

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

    fun json(): JSONObject = JSONObject().also { json -> kinds.forEach { json.put(it.key, JSONArray(this[it])) } }

    companion object {
        val kinds = ToolKind.entries

        fun of(json: JSONObject?) = kinds.fold(ToolLists()) { lists, kind -> lists.with(kind, json?.texts(kind.key).orEmpty()) }
    }
}

/** One kind of tool: its key on the server and its name for people. */
enum class ToolKind(val key: String, private val words: String) {
    COLLECTIONS("collections", "Knowledge collections"),
    SKILLS("skills", "Skills"),
    ADDONS("addons", "Add-ons"),
    CONNECTORS("connectors", "MCP connectors"),
    MCP_SERVERS("mcp_servers", "MCP servers of a model");

    val title get() = tr(words)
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

    private fun path(id: String, rest: String = "") = Http.path(BASE, id) + rest

    suspend fun list(http: Http) = http.get(BASE).objects("projects").map(::project)

    suspend fun get(http: Http, id: String) = project(http.get(path(id)))

    suspend fun create(http: Http, name: String, description: String, limit: ToolLists, attached: ToolLists) =
        project(http.post(BASE, body(name, description, limit, attached)))

    suspend fun update(http: Http, id: String, name: String, description: String, limit: ToolLists, attached: ToolLists) =
        project(http.patch(path(id), body(name, description, limit, attached)))

    /** Its folder goes to the server's Trash; its agents stop working; its chats lose it. */
    suspend fun delete(http: Http, id: String) = http.delete(path(id))

    suspend fun archive(http: Http, id: String) = http.post(path(id, "/archive"))

    suspend fun restore(http: Http, id: String) = http.post(path(id, "/restore"))

    suspend fun chats(http: Http, id: String) = Chats.inProject(http, id)

    suspend fun agents(http: Http, id: String) = http.get(path(id, "/agents")).objects("agents").map {
        ProjectAgent(
            it.getString("id"), it.text("name"), it.text("description"), it.text("model"),
            it.optBoolean("unavailable"), it.text("files_mode") == "write", it.optBoolean("memory_write"),
        )
    }

    /** The projects others share with the person, by a reference that only reads them; none on a server that doesn't have this. */
    suspend fun shared(http: Http) = optional(emptyList()) {
        http.get("$BASE/shared").objects("projects").map {
            Project(it.getString("ref"), it.text("name"), it.text("description"), status = it.optString("status", Project.ACTIVE), error = it.text("error"), owner = it.text("owner_name").ifBlank { "someone" })
        }
    }

    suspend fun sharedMemory(http: Http, ref: String) = memory(http.get(Http.path("$BASE/shared", ref) + "/memory"))

    /** What runs by itself in the project; no automations for a person who may not use them. */
    suspend fun work(http: Http, id: String): ProjectWork {
        val triggers = optional(JSONObject()) { http.get(path(id, "/triggers")) }
        val loops = http.get(path(id, "/loops")).optJSONArray("loops")
        return work(triggers, loops.objects())
    }

    /** A workflow that a trigger starts is one automation with it. */
    fun work(triggers: JSONObject, loops: List<JSONObject>): ProjectWork {
        val flows = triggers.objects("workflows")
        val own = triggers.objects("triggers").filterNot { it.optBoolean("proposed") }.map { trigger ->
            ProjectAutomation(trigger.getString("id"), trigger.text("name"), trigger.optBoolean("enabled"), trigger.text("agent_name"), trigger.text("next"), flows.any { it.text("trigger_id") == trigger.getString("id") })
        }
        val known = own.map(ProjectAutomation::key)
        val rest = flows.filter { it.text("trigger_id") !in known }.map { ProjectAutomation(it.text("trigger_id").ifEmpty { it.getString("id") }, it.text("name"), it.optBoolean("enabled"), steps = true) }
        return ProjectWork(own + rest, loops.map { ProjectLoop(it.getString("id"), it.text("chat_id"), it.text("chat_title"), it.text("prompt"), it.text("state")) })
    }

    suspend fun connections(http: Http, id: String) = http.get(path(id, "/connections")).objects("connections").map {
        ProjectConnection(it.getString("id"), it.text("name"), it.text("kind"), it.text("agent_name"), it.optBoolean("enabled"))
    }

    /** How many triggers the project's agents have; they stop when it is deleted. */
    suspend fun triggerCount(http: Http, id: String) = http.get(path(id, "/triggers")).optJSONArray("triggers")?.length() ?: 0

    suspend fun memory(http: Http, id: String) = memory(http.get(path(id, "/memory")))

    private fun memory(json: JSONObject) =
        ProjectMemory(json.text("index"), json.objects("files").map { MemoryFile(it.getString("name"), it.optLong("size"), it.text("modified")) })

    /** One memory file's text, read through the person's files (the memory call lists names only). */
    suspend fun memoryText(http: Http, project: Project, file: String) =
        Chats.file(http, "/Projects/${project.slug}/memory/$file").decodeToString()

    /**
     * Saves [text] as memory [file], which was [before] when the person began to edit it ("" when new).
     * Chats write to these files too, and the server just replaces them, so it is read again first: a
     * file that changed meanwhile isn't overwritten.
     */
    suspend fun saveMemory(http: Http, project: Project, file: String, before: String, text: String) {
        check(text.encodeToByteArray().size <= MEMORY_MAX) { tr("{} is too large: a memory file holds at most 16 KB.", file) }
        val now = if (file == INDEX) memory(http, project.id).index else optional("") { memoryText(http, project, file) }
        check(now == before) { tr("{} changed on the server while you were editing, so nothing was saved. Copy your text, go back, and open the file again.", file) }
        http.put(path(project.id, "/memory/") + Http.encode(file), JSONObject().put("content", text))
    }

    /** The memory file every chat of a project reads. */
    const val INDEX = "index.md"

    /** Puts a chat in [projectId], or takes it out of its project when empty. The chat must be idle. */
    suspend fun move(http: Http, chat: String, projectId: String) =
        http.put(Chats.path(chat, "/project"), JSONObject().put("project_id", projectId))

    /** The other projects [chat] reads from (read only), replacing the earlier list. */
    suspend fun pull(http: Http, chat: String, projectIds: List<String>) =
        http.put(Chats.path(chat, "/projects"), JSONObject().put("project_ids", JSONArray(projectIds)))

    /** Saves an agent again as it is, which connects it to its project's folders again. */
    suspend fun reconnect(http: Http, agent: String) =
        http.put(Http.path("/api/chats/agents", agent), http.get(Http.path("/api/chats/agents", agent)))

    /**
     * What is installed that a project can name, by kind; a kind that couldn't be read is left out, so
     * its entries are neither offered nor marked missing. MCP servers come from the chat [models]' own settings.
     */
    suspend fun choices(http: Http, models: List<String>): Map<ToolKind, List<ToolChoice>> = coroutineScope {
        fun <T> read(call: suspend () -> T) = async { runCatching { call() }.getOrNull() }
        val tools = read { http.get("/api/chats/draft/tools") }
        val skills = read { Skills.working(http.get("/api/chats/skills")).map { ToolChoice(it.getString("name"), it.getString("name"), !it.optBoolean("locked")) } }
        val collections = read { Knowledge.collections(http).map { ToolChoice(it, it) } }
        val servers = models.take(MAX_MODELS).map { model ->
            read { http.get(Http.path("/v1/mcp/servers", model)).objects("servers").map { ToolChoice(it.getString("name"), it.getString("name")) } }
        }.awaitAll()
        mapOf(
            ToolKind.SKILLS to skills.await(),
            ToolKind.ADDONS to tools.await()?.objects("addons")?.map { ToolChoice(it.getString("id"), it.text("title").ifBlank { it.getString("id") }) },
            ToolKind.CONNECTORS to tools.await()?.objects("connectors")?.map { ToolChoice(it.getString("id"), it.text("name").ifBlank { it.getString("id") }, it.optBoolean("usable", true)) },
            ToolKind.COLLECTIONS to collections.await(),
            ToolKind.MCP_SERVERS to servers.filterNotNull().takeIf { it.size == servers.size }?.flatten(),
        ).mapNotNull { (kind, list) -> list?.let { kind to it.distinctBy(ToolChoice::value).sortedBy { choice -> choice.label.lowercase() } } }.toMap()
    }

    /** The most models whose MCP servers are read for [choices]. */
    private const val MAX_MODELS = 24

    private fun body(name: String, description: String, limit: ToolLists, attached: ToolLists) = JSONObject()
        .put("name", name.trim())
        .put("description", description.trim())
        .put("defaults", limit.json())
        .put("attached", attached.json())

    private fun project(json: JSONObject) = Project(
        id = json.getString("id"),
        name = json.text("name"),
        description = json.text("description"),
        slug = json.text("slug"),
        status = json.optString("status", Project.ACTIVE),
        error = json.text("error"),
        updated = json.text("updated"),
        chatCount = json.optInt("chat_count"),
        agentCount = json.optInt("agent_count"),
        limit = ToolLists.of(json.optJSONObject("defaults")),
        attached = ToolLists.of(json.optJSONObject("attached")),
        attachedBlocked = json.optBoolean("attached_blocked"),
        skillsBlocked = json.optBoolean("skills_blocked"),
    )
}
