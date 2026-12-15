package app.localchat

/** Where the app talks to. Nothing else is ever contacted. */
data class ServerConfig(val baseUrl: String, val apiKey: String, val model: String)

/** One chat turn, in the OpenAI-compatible shape LocalAI expects. */
data class Message(val role: String, val content: String)

data class Conversation(val id: String, val title: String, val messages: List<Message>)

fun Conversation.plus(message: Message) = copy(messages = messages + message)

fun Conversation.appendToLast(text: String) =
    copy(messages = messages.dropLast(1) + messages.last().let { it.copy(content = it.content + text) })

fun Conversation.titledFrom(text: String) =
    if (title.isEmpty()) copy(title = text.lineSequence().first().take(48)) else this
