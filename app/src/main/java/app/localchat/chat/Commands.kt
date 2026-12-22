package app.localchat.chat

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.localchat.Session
import app.localchat.agents.Agent
import app.localchat.agents.Agents
import app.localchat.automations.Repeat
import app.localchat.automations.Run
import app.localchat.core.objects
import app.localchat.core.optional
import app.localchat.core.text
import app.localchat.core.tr
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import org.json.JSONObject

/** One of the person's own commands (LocalAI/commands.json): a [template] with {{arguments}}, or the name of a [tool] to ask for. */
data class OwnCommand(val name: String, val detail: String, val template: String = "", val args: List<Pair<String, String>> = emptyList(), val tool: String = "") {
    /** The message it stands for: what was typed after it fills the arguments in order (the last takes the rest), or follows its words. */
    fun expand(typed: String): String {
        val rest = typed.trim()
        if (tool.isNotEmpty() || args.isEmpty()) return "${if (tool.isEmpty()) template else tr("Use the {} tool.", tool)} $rest".trim()
        val given = if (rest.isEmpty()) emptyList() else rest.split(Regex("\\s+"), args.size)
        val values = args.mapIndexed { at, (name, default) -> name to given.getOrElse(at) { default } }.toMap()
        return Regex("\\{\\{\\s*([^{}]*?)\\s*\\}\\}").replace(template) { values[it.groupValues[1]] ?: it.value }
    }
}

/** What a "/" line in the message box asks for. */
sealed interface Order {
    /** A message for a skill or a saved agent. */
    data class Send(val text: String, val aim: Aim) : Order

    /** One of the person's own commands: its [text] goes into the box, to be read before it is sent. */
    data class Write(val text: String) : Order

    data class SetGoal(val text: String) : Order
    data object ResumeGoal : Order
    data object ClearGoal : Order

    /** Repeat [prompt] every [interval] ("" when the model asks for it). */
    data class Repeat(val interval: String, val prompt: String) : Order
    data object StopLoops : Order
    data object Compact : Order
    data object Clear : Order

    /** The line can't run as typed; [text] says what is missing. */
    data class Wrong(val text: String) : Order
}

/** One row of the list that "/" opens: tapping it puts [insert] in the message box. */
data class CommandRow(val name: String, val detail: String, val insert: String)

/** What "/" commands can name in a chat: the [skills] that are on, the saved [agents] it may start ([agentsOn]), and the person's [own] commands. */
data class CommandNames(val skills: List<Switch> = emptyList(), val agents: List<Agent> = emptyList(), val agentsOn: Boolean = false, val own: List<OwnCommand> = emptyList())

/** The "/" commands of the message box, by the same rules as LocalAI's web page. */
object Commands {
    private val builtIn get() = listOf(
        CommandRow("/goal", tr("Keep working until it is done"), "/goal "),
        CommandRow("/loop", tr("Repeat a message, such as /loop 2h check the prices"), "/loop "),
        CommandRow("/compact", tr("Summarise older messages for the model"), "/compact"),
        CommandRow("/clear", tr("The model forgets the chat so far"), "/clear"),
        CommandRow("/skill", tr("Run one of your skills"), "/skill "),
        CommandRow("/agent", tr("Hand a task to a saved agent"), "/agent "),
    )

    /** LocalAI's own command names; a skill called one of these runs only as "/skill name". */
    private val reserved = setOf(
        "about", "agent", "agents", "apps", "assistant", "attach", "chat", "chats", "clear", "compact", "delete", "docs", "effort", "export", "find",
        "gallery", "goal", "help", "import", "installed", "knowledge", "loop", "mcp", "memory", "model", "models", "new", "settings", "skill", "skills", "stop",
    )

    private val interval = Regex("(?:\\d+[smh])+")

    /** Whether [text] may be a command, so its names have to be known before it is sent. */
    fun looksLike(text: String) = text.startsWith("/")

    /** The rows to offer for what is typed so far; none once the command's name is complete and its words follow. */
    fun rows(text: String, names: CommandNames): List<CommandRow> {
        if (!looksLike(text) || '\n' in text) return emptyList()
        val typed = text.lowercase()
        val word = typed.substringAfter(' ', "")
        val offered = when {
            typed.startsWith("/skill ") -> names.skills.map { CommandRow(it.title, it.detail, "/skill ${it.title} ") }.filter { word in it.name.lowercase() }
            typed.startsWith("/agent ") -> names.agents.takeIf { names.agentsOn }.orEmpty().map { CommandRow(it.name, it.description, "/agent ${it.name} ") }.filter { word in it.name.lowercase() }
            ' ' in typed -> emptyList()
            else -> (names.own.map { CommandRow("/${it.name}", it.detail, if (it.args.isEmpty()) it.expand("") else "/${it.name} ") } +
                builtIn.filter { (it.name != "/skill" || names.skills.isNotEmpty()) && (it.name != "/agent" || names.agents.isNotEmpty()) } +
                names.skills.filter { it.title !in reserved && names.own.none { own -> own.name == it.title } }.map { CommandRow("/${it.title}", it.detail, "/${it.title} ") })
                .filter { it.name.startsWith(typed) }
        }
        return offered.filter { it.insert != text }
    }

    /** What [text] asks for; null when it is a message like any other (such as one that starts with a file's path). */
    fun read(text: String, names: CommandNames): Order? {
        if (!looksLike(text)) return null
        val name = text.drop(1).takeWhile { !it.isWhitespace() }
        val rest = text.drop(1 + name.length).trim()
        names.own.firstOrNull { it.name == name }?.let { return Order.Write(it.expand(rest)) }
        return when (name.lowercase()) {
            "goal" -> when (rest.lowercase()) {
                "" -> Order.Wrong(tr("Write what the goal is after /goal."))
                "clear" -> Order.ClearGoal
                "resume" -> Order.ResumeGoal
                else -> Order.SetGoal(rest)
            }
            "loop" -> loop(rest)
            "compact" -> Order.Compact
            "clear" -> Order.Clear
            "skill" -> names.skills.firstOrNull { it.title == rest.substringBefore(' ') }?.let { Order.Send(rest.substringAfter(' ', "").trim(), Aim(skill = it.title)) }
                ?: Order.Wrong(tr("No skill called “{}” is on in this chat.", rest.substringBefore(' ')))
            "agent" -> agent(rest, names)
            in reserved -> null
            else -> names.skills.firstOrNull { it.title == name }?.let { Order.Send(rest, Aim(skill = it.title)) }
        }
    }

    private fun loop(rest: String): Order {
        val first = rest.substringBefore(' ')
        val every = first.takeIf(interval::matches).orEmpty()
        val prompt = rest.removePrefix(every).trim()
        return when {
            rest.lowercase() == "stop" -> Order.StopLoops
            prompt.isEmpty() -> Order.Wrong(tr("Type /loop, how often if you want, and what to repeat. For example: /loop 2h check the prices."))
            else -> Order.Repeat(every, prompt)
        }
    }

    /** The agent whose name starts [rest] (the longest that does, since names may hold spaces), then its task. */
    private fun agent(rest: String, names: CommandNames): Order {
        if (!names.agentsOn) return Order.Wrong(tr("Turn on saved agents for this chat first, in its tools."))
        val agent = names.agents.filter { "$rest ".startsWith(it.name + " ", ignoreCase = true) }.maxByOrNull { it.name.length } ?: return Order.Wrong(tr("No saved agent has that name."))
        val task = rest.drop(agent.name.length).trim()
        return if (task.isEmpty()) Order.Wrong(tr("Write the task after {}.", agent.name)) else Order.Send(task, Aim(agent = agent.id))
    }

    /** The commands in the person's commands.json. */
    fun own(json: JSONObject): List<OwnCommand> = json.objects("commands").map { command ->
        OwnCommand(
            command.text("name"), command.text("description"), command.text("template"),
            command.objects("args").map { it.text("name") to it.text("default") }, command.text("tool"),
        )
    }.filter { it.name.isNotEmpty() && (it.template.isNotEmpty() || it.tool.isNotEmpty()) }
}

/** The names "/" commands can use in the open chat, read from the server when a "/" is first typed. */
class CommandBook(private val session: Session, private val chat: () -> ToolsOf) {
    var names by mutableStateOf(CommandNames()); private set

    /** Reads the names; a part the server doesn't give (skills or files switched off) is left empty. When it can't be reached, the last names stay. */
    suspend fun load() = coroutineScope {
        val http = session.http
        val about = chat()
        val tools = async { optional(emptyList()) { Tools.of(http, about) } }
        val agents = async { optional(emptyList()) { Agents.list(http) } }
        val own = async { optional(emptyList()) { Commands.own(HomeFiles.read(http, "commands").data) } }
        names = CommandNames(
            skills = tools.await().filter { it.kind == SwitchKind.SKILL && it.on },
            agents = agents.await(),
            agentsOn = tools.await().any { it.id == Tools.SAVED_AGENTS && it.on && it.usable },
            own = own.await(),
        )
    }
}
