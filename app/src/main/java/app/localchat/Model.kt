package app.localchat

/** Where the app talks to. Nothing else is ever contacted. */
data class ServerConfig(val baseUrl: String, val apiKey: String, val model: String)
