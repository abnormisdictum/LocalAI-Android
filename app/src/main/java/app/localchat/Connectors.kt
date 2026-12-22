package app.localchat

import org.json.JSONObject
import java.io.Serializable

/** An MCP server the server's chats and agents can use: reached over http, or started as a command. */
data class Connector(
    val id: String = "",
    val name: String = "",
    val transport: String = "http",
    val url: String = "",
    val command: String = "",
    val args: List<String> = emptyList(),
    val enabled: Boolean = true,
    val agentsOnly: Boolean = false,
    val hasToken: Boolean = false,
    val hasHeaders: Boolean = false,
    val hasEnv: Boolean = false,
    /** Set by a plugin: such a connector can't be changed here. */
    val plugin: String = "",
) : Serializable

/** Secrets to send with a save: null leaves the stored one, empty clears it. Headers and env are "NAME: value" / "NAME=value" lines. */
data class ConnectorSecrets(val token: String? = null, val headers: String? = null, val env: String? = null)

/** What a connection test found: the tools (with what they do), or why it failed. */
data class ConnectorTest(val ok: Boolean, val tools: List<Pair<String, String>>, val error: String)

/** The server's MCP connectors (/api/chats/mcp-connectors). */
object Connectors {
    private const val BASE = "/api/chats/mcp-connectors"

    /** How an agent names this connector in its list of MCP servers. */
    fun ref(connector: Connector) = "connector:" + connector.id

    suspend fun list(config: ServerConfig) = Json.objects(JSONObject(Api.get(config, BASE)).optJSONArray("connectors")).map(::connector)

    /** Creates the connector when it has no id yet, otherwise updates it; [secrets] left null stay as they are. */
    suspend fun save(config: ServerConfig, connector: Connector, secrets: ConnectorSecrets = ConnectorSecrets()) =
        body(connector, secrets).let { if (connector.id.isEmpty()) Api.post(config, BASE, it) else Api.put(config, Api.path(BASE, connector.id), it) }

    suspend fun delete(config: ServerConfig, connector: Connector) = Api.delete(config, Api.path(BASE, connector.id))

    /** Connects to the MCP server and says which tools it offers, or why it failed. */
    suspend fun test(config: ServerConfig, connector: Connector) =
        JSONObject(Api.post(config, Api.path(BASE, connector.id) + "/test")).let { json ->
            val details = Json.objects(json.optJSONArray("tool_details")).map { it.optString("name") to it.optString("description") }
            ConnectorTest(
                json.optBoolean("ok"),
                details.ifEmpty { Json.strings(json.optJSONArray("tools")).map { it to "" } },
                listOf(json.optString("error"), json.optString("output")).filter(String::isNotBlank).joinToString("\n"),
            )
        }

    /** "Name: value" (or "NAME=value") lines as a JSON object; blank lines are skipped. */
    fun pairs(text: String, separator: Char) = JSONObject(
        text.lines().filter { separator in it }.associate { it.substringBefore(separator).trim() to it.substringAfter(separator).trim() },
    )

    private fun connector(json: JSONObject) = Connector(
        id = json.getString("id"),
        name = json.optString("name"),
        transport = json.optString("transport", "http"),
        url = json.optString("url"),
        command = json.optString("command"),
        args = Json.strings(json.optJSONArray("args")),
        enabled = json.optBoolean("enabled"),
        agentsOnly = json.optBoolean("agents_only"),
        hasToken = json.optBoolean("has_token"),
        hasHeaders = json.optBoolean("has_headers"),
        hasEnv = json.optBoolean("has_env"),
        plugin = json.optString("plugin_install"),
    )

    private fun body(connector: Connector, secrets: ConnectorSecrets) = JSONObject()
        .put("name", connector.name)
        .put("transport", connector.transport)
        .put("url", connector.url)
        .put("command", connector.command)
        .put("args", Json.array(connector.args))
        .put("enabled", connector.enabled)
        .put("agents_only", connector.agentsOnly)
        .putOpt("token", secrets.token)
        .putOpt("headers", secrets.headers?.let { pairs(it, ':') })
        .putOpt("env", secrets.env?.let { pairs(it, '=') })
        .toString()
}
