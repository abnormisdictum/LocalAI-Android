package app.localchat

import org.json.JSONObject

/** An MCP server the server's chats and agents can use: reached over http, or started as a command. */
data class Connector(
    val id: String = "",
    val name: String = "",
    val transport: String = "http",
    val url: String = "",
    val command: String = "",
    val args: List<String> = emptyList(),
    val enabled: Boolean = true,
)

/** The server's MCP connectors (/api/chats/mcp-connectors). */
object Connectors {
    private const val BASE = "/api/chats/mcp-connectors"

    /** How an agent names this connector in its list of MCP servers. */
    fun ref(connector: Connector) = "connector:" + connector.id

    suspend fun list(config: ServerConfig) = Json.objects(JSONObject(Api.get(config, BASE)).optJSONArray("connectors")).map(::connector)

    /** Creates the connector when it has no id yet, otherwise updates it. Secrets (tokens, env) are left as they are. */
    suspend fun save(config: ServerConfig, connector: Connector) =
        if (connector.id.isEmpty()) Api.post(config, BASE, body(connector)) else Api.put(config, "$BASE/${connector.id}", body(connector))

    suspend fun delete(config: ServerConfig, connector: Connector) = Api.delete(config, "$BASE/${connector.id}")

    /** Connects to the MCP server and says which tools it offers, or why it failed. */
    suspend fun test(config: ServerConfig, connector: Connector): String =
        JSONObject(Api.post(config, "$BASE/${connector.id}/test")).let { json ->
            if (json.optBoolean("ok")) "Works. Tools: " + Json.strings(json.optJSONArray("tools")).joinToString()
            else "Failed: " + json.optString("error")
        }

    private fun connector(json: JSONObject) = Connector(
        id = json.getString("id"),
        name = json.optString("name"),
        transport = json.optString("transport", "http"),
        url = json.optString("url"),
        command = json.optString("command"),
        args = Json.strings(json.optJSONArray("args")),
        enabled = json.optBoolean("enabled"),
    )

    private fun body(connector: Connector) = JSONObject()
        .put("name", connector.name)
        .put("transport", connector.transport)
        .put("url", connector.url)
        .put("command", connector.command)
        .put("args", Json.array(connector.args))
        .put("enabled", connector.enabled)
        .put("agents_only", false)
        .toString()
}
