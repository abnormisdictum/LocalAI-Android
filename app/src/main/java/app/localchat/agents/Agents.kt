package app.localchat.agents

import app.localchat.core.Http
import app.localchat.core.objects
import app.localchat.core.text
import app.localchat.core.tr
import app.localchat.core.texts
import java.io.Serializable
import org.json.JSONArray
import org.json.JSONObject

/**
 * A saved agent: a model with instructions and the tools and knowledge it may use. [projectId] is the
 * project it belongs to, set when it is made and fixed after; [fenced] when it works only in folders of
 * its own, so its chats can't be in a project. [sharedBy] is who shared it, for an agent that isn't the
 * person's own: it can be used, not changed. [extras] says what else was set on LocalAI's web page.
 */
data class Agent(
    val id: String = "",
    val name: String = "",
    val description: String = "",
    val instructions: String = "",
    val model: String = "",
    val mcpServers: List<String> = emptyList(),
    val collections: List<String> = emptyList(),
    val memory: String = "mine_and_own",
    val memorySave: String = "",
    val builtins: List<String> = emptyList(),
    val projectId: String = "",
    val fenced: Boolean = false,
    val shared: Boolean = false,
    val sharedBy: String = "",
    val extras: String = "",
    val gives: String = "",
) : Serializable

/** A starter agent the server offers. */
data class AgentTemplate(val id: String, val name: String, val description: String)

/** An extra ability an agent can be given; [sensitive] ones change what it may reach. */
data class Grant(val name: String, val title: String, val description: String, val sensitive: Boolean)

/** The server's saved agents (/api/chats/agents). */
object Agents {
    private const val BASE = "/api/chats/agents"

    suspend fun list(http: Http) =
        http.get(BASE).objects("agents").map(::agent)

    suspend fun get(http: Http, id: String) = agent(http.get(Http.path(BASE, id)))

    /**
     * Creates the agent when it has no id yet, otherwise updates it. The server replaces the whole agent, so
     * the update starts from what it has now: everything this app doesn't show stays as it was set there.
     */
    suspend fun save(http: Http, agent: Agent) =
        if (agent.id.isEmpty()) http.post(BASE, body(JSONObject(), agent))
        else Http.path(BASE, agent.id).let { path -> http.put(path, body(http.get(path), agent)) }

    /** Deletes an agent; [keepNotes] keeps the notes it saved. */
    suspend fun delete(http: Http, agent: Agent, keepNotes: Boolean = true) =
        http.delete(Http.path(BASE, agent.id) + "?memory=" + if (keepNotes) "keep" else "delete")

    suspend fun templates(http: Http) = http.get("$BASE/templates").objects("templates")
        .map { AgentTemplate(it.getString("id"), it.text("name"), it.text("description")) }

    suspend fun fromTemplate(http: Http, template: AgentTemplate) = http.post(Http.path("$BASE/templates", template.id) + "/create")

    suspend fun grants(http: Http) = http.get("$BASE/builtin-grants").objects("grants")
        .map { Grant(it.getString("name"), it.text("title"), it.text("description"), it.optBoolean("sensitive")) }

    private fun agent(json: JSONObject) = Agent(
        id = json.getString("id"),
        name = json.text("name"),
        description = json.text("description"),
        instructions = json.text("instructions"),
        model = json.text("model"),
        mcpServers = json.texts("mcp_servers"),
        collections = json.texts("collections"),
        memory = json.text("memory"),
        memorySave = json.text("memory_save"),
        builtins = json.texts("builtins"),
        projectId = json.text("project_id"),
        shared = json.optJSONObject("access")?.text("role").orEmpty() !in setOf("", "owner"),
        sharedBy = json.optJSONObject("access")?.text("owner").orEmpty(),
        extras = extras(json),
        gives = json.objects("gives").firstOrNull()?.text("path").orEmpty(),
        fenced = (json.optJSONArray("folders")?.length() ?: 0) > 0 || json.optJSONObject("folder") != null,
    )

    /** "2 add-ons, 1 skill": what an agent has that this app doesn't show; "" for nothing. */
    private fun extras(json: JSONObject): String {
        fun count(key: String, one: String, more: String) = when (val count = json.optJSONArray(key)?.length() ?: 0) {
            0 -> null
            1 -> one
            else -> more.format(count)
        }
        return listOfNotNull(
            count("addons", tr("1 add-on"), tr("%d add-ons")),
            count("skills", tr("1 skill"), tr("%d skills")),
            count("plugins", tr("1 plugin"), tr("%d plugins")),
        ).joinToString()
    }

    /** [base] with everything the app can change taken from [agent]. */
    private fun body(base: JSONObject, agent: Agent) = base
        .put("name", agent.name)
        .put("description", agent.description)
        .put("instructions", agent.instructions)
        .put("model", agent.model)
        .put("mcp_servers", JSONArray(agent.mcpServers))
        .put("collections", JSONArray(agent.collections))
        .put("memory", agent.memory.takeIf(String::isNotBlank))
        .put("memory_save", agent.memorySave.takeIf(String::isNotBlank))
        .put("builtins", JSONArray(agent.builtins))
        .put("project_id", agent.projectId.takeIf(String::isNotBlank))
}
