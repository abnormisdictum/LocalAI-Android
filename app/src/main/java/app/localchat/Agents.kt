package app.localchat

import org.json.JSONObject

/** A saved agent: a model with instructions and the tools and knowledge it may use. */
data class Agent(
    val id: String = "",
    val name: String = "",
    val description: String = "",
    val instructions: String = "",
    val model: String = "",
    val mcpServers: List<String> = emptyList(),
    val collections: List<String> = emptyList(),
)

/** The server's saved agents (/api/chats/agents). */
object Agents {

    suspend fun list(config: ServerConfig) =
        Json.objects(JSONObject(Api.get(config, "/api/chats/agents")).getJSONArray("agents")).map(::agent)

    /** Creates the agent when it has no id yet, otherwise updates it. */
    suspend fun save(config: ServerConfig, agent: Agent) =
        if (agent.id.isEmpty()) Api.post(config, "/api/chats/agents", body(agent)) else Api.put(config, "/api/chats/agents/${agent.id}", body(agent))

    suspend fun delete(config: ServerConfig, agent: Agent) = Api.delete(config, "/api/chats/agents/${agent.id}")

    private fun agent(json: JSONObject) = Agent(
        id = json.getString("id"),
        name = json.optString("name"),
        description = json.optString("description"),
        instructions = json.optString("instructions"),
        model = json.optString("model"),
        mcpServers = Json.strings(json.optJSONArray("mcp_servers")),
        collections = Json.strings(json.optJSONArray("collections")),
    )

    private fun body(agent: Agent) = JSONObject()
        .put("name", agent.name)
        .put("description", agent.description)
        .put("instructions", agent.instructions)
        .put("model", agent.model)
        .put("mcp_servers", Json.array(agent.mcpServers))
        .put("collections", Json.array(agent.collections))
        .toString()
}
