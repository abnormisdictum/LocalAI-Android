package app.localchat

import org.json.JSONObject

/**
 * A saved agent: a model with instructions and the tools and knowledge it may use. [projectId] is the
 * project it belongs to, set when it is made and fixed after; [fenced] when it works only in folders of
 * its own, so its chats can't be in a project.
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
)

/** A starter agent the server offers. */
data class AgentTemplate(val id: String, val name: String, val description: String)

/** An extra ability an agent can be given; [sensitive] ones change what it may reach. */
data class Grant(val name: String, val title: String, val description: String, val sensitive: Boolean)

/** The server's saved agents (/api/chats/agents). */
object Agents {
    private const val BASE = "/api/chats/agents"

    suspend fun list(config: ServerConfig) =
        Json.objects(JSONObject(Api.get(config, BASE)).getJSONArray("agents")).map(::agent)

    /** Creates the agent when it has no id yet, otherwise updates it. */
    suspend fun save(config: ServerConfig, agent: Agent) =
        if (agent.id.isEmpty()) Api.post(config, BASE, body(agent)) else Api.put(config, Api.path(BASE, agent.id), body(agent))

    /** Deletes an agent; [keepNotes] keeps the notes it saved. */
    suspend fun delete(config: ServerConfig, agent: Agent, keepNotes: Boolean = true) =
        Api.delete(config, Api.path(BASE, agent.id) + "?memory=" + if (keepNotes) "keep" else "delete")

    suspend fun templates(config: ServerConfig) = Json.objects(JSONObject(Api.get(config, "$BASE/templates")).optJSONArray("templates"))
        .map { AgentTemplate(it.getString("id"), it.optString("name"), it.optString("description")) }

    suspend fun fromTemplate(config: ServerConfig, template: AgentTemplate) = Api.post(config, Api.path("$BASE/templates", template.id) + "/create")

    suspend fun grants(config: ServerConfig) = Json.objects(JSONObject(Api.get(config, "$BASE/builtin-grants")).optJSONArray("grants"))
        .map { Grant(it.getString("name"), it.optString("title"), it.optString("description"), it.optBoolean("sensitive")) }

    private fun agent(json: JSONObject) = Agent(
        id = json.getString("id"),
        name = json.optString("name"),
        description = json.optString("description"),
        instructions = json.optString("instructions"),
        model = json.optString("model"),
        mcpServers = Json.strings(json.optJSONArray("mcp_servers")),
        collections = Json.strings(json.optJSONArray("collections")),
        memory = json.optString("memory"),
        memorySave = json.optString("memory_save"),
        builtins = Json.strings(json.optJSONArray("builtins")),
        projectId = json.optString("project_id"),
        fenced = (json.optJSONArray("folders")?.length() ?: 0) > 0 || json.optJSONObject("folder") != null,
    )

    private fun body(agent: Agent) = JSONObject()
        .put("name", agent.name)
        .put("description", agent.description)
        .put("instructions", agent.instructions)
        .put("model", agent.model)
        .put("mcp_servers", Json.array(agent.mcpServers))
        .put("collections", Json.array(agent.collections))
        .put("memory", agent.memory.takeIf(String::isNotBlank))
        .put("memory_save", agent.memorySave.takeIf(String::isNotBlank))
        .put("builtins", Json.array(agent.builtins))
        .put("project_id", agent.projectId.takeIf(String::isNotBlank))
        .toString()
}
