package app.localchat.skills

import app.localchat.core.Http
import app.localchat.core.Upload
import app.localchat.core.objects
import app.localchat.core.text
import app.localchat.core.tr
import app.localchat.files.Parcel
import java.io.Serializable
import org.json.JSONObject

/** Where a skill comes from, by the server's [key], nearest first; [title] heads its group. */
enum class SkillSource(val key: String, private val words: String) {
    PROJECT("project", "Of the project"), PERSONAL("personal", "Yours"), AGENT("agent", "Written by your agents"), FOLDER("folder", "From your files"),
    SHARED("shared", "Shared with everyone"), PLUGIN("plugin", "From plugins"), ADDON("addon", "From add-ons"), BUILTIN("builtin", "From LocalAI");

    val title get() = tr(words)
}

/**
 * A skill: instructions a model opens when a task matches its [description]. [from] names its add-on,
 * agent or plugin, and [owner] is how the server tells apart those of one name ("addon=x"). [state] says
 * why it isn't used now, or that it is new; "" for one in use.
 */
data class Skill(
    val name: String,
    val description: String = "",
    val source: SkillSource = SkillSource.PERSONAL,
    val from: String = "",
    val owner: String = "",
    val editable: Boolean = false,
    val removable: Boolean = false,
    val state: String = "",
    val broken: Boolean = false,
) : Serializable {
    val key get() = "${source.key}/$owner/$name"

    /** The names of its page. */
    val names get() = listOfNotNull(source.key, name, owner.ifEmpty { null })
}

/** A skill as its form holds it; [isNew] until the server has it. */
data class SkillDraft(val name: String = "", val description: String = "", val body: String = "", val source: SkillSource = SkillSource.PERSONAL, val project: String = "", val isNew: Boolean = true) : Serializable {
    /** What is missing or wrong, in words; null when it can be saved. */
    val problem
        get() = when {
            !NAME.matches(name) -> tr("A name has small letters, digits and single dashes, such as weekly-review.")
            description.isBlank() -> tr("Say when to use it: the model chooses by that.")
            body.isBlank() -> tr("Write the instructions.")
            else -> null
        }

    companion object {
        private val NAME = Regex("[a-z0-9]+(-[a-z0-9]+)*")
        private val HEAD = Regex("^\uFEFF?---\\s*\\n(.*?)\\n---\\s*(?:\\n|$)", RegexOption.DOT_MATCHES_ALL)

        /** The skill in a Markdown file: its name and description stand between "---" lines at the top. One without them is named after its [file]. */
        fun of(text: String, file: String): SkillDraft {
            val clean = text.replace("\r\n", "\n")
            val head = HEAD.find(clean)
            val lines = head?.groupValues?.get(1)?.lines().orEmpty()
            return SkillDraft(
                name = value(lines, "name").ifEmpty { file.substringBeforeLast('.') }.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-'),
                description = value(lines, "description"),
                body = clean.substring(head?.range?.last?.plus(1) ?: 0).trim(),
            )
        }

        /** The value of [key] among the [lines] of a file's head: on its line, or on the indented lines below it. */
        private fun value(lines: List<String>, key: String): String {
            val at = lines.indexOfFirst { it.startsWith("$key:") }
            if (at < 0) return ""
            val first = lines[at].substringAfter(':').trim().takeUnless { it.matches(Regex("[>|][+-]?")) }.orEmpty()
            val more = lines.drop(at + 1).takeWhile { it.startsWith(" ") }.map(String::trim)
            val whole = (listOf(first) + more).filter(String::isNotEmpty).joinToString(" ")
            return if (whole.length > 1 && whole.first() == whole.last() && whole.first() in "\"'") whole.substring(1, whole.length - 1) else whole
        }
    }
}

/** The server's skills (/api/chats/skills). */
object Skills {
    private const val BASE = "/api/chats/skills"

    /** Every skill the person has, those of their agents too; or only those of [project]. */
    suspend fun list(http: Http, project: String = "") =
        read(http.get(if (project.isEmpty()) "$BASE?agents=true" else "$BASE?layer=project&project=${Http.encode(project)}"), project)

    /** The skill whose page has these [names]; null when it is gone. */
    suspend fun find(http: Http, names: List<String>) =
        list(http, names.getOrElse(2) { "" }.substringAfter("project=", "")).find { it.names == names }

    fun read(json: JSONObject, project: String = "") = json.objects("skills").map { skill(it, project) }
        .sortedWith(compareBy<Skill> { it.source }.thenBy(Skill::name))

    /** The skills in an answer that run when called by name: not those that can't be read, or that another of the same name replaces. */
    fun working(json: JSONObject) = json.objects("skills").filter { !broken(it) && !replaced(it) }

    /** The server says why it can't read a skill, in words. */
    private fun broken(json: JSONObject) = json.text("invalid").isNotEmpty()

    private fun replaced(json: JSONObject) = json.text("shadowed").isNotEmpty() || json.text("shadowed_by").isNotEmpty()

    /** [skill] with its text, to read or change. */
    suspend fun open(http: Http, skill: Skill) = http.get(path(skill)).let {
        SkillDraft(skill.name, it.text("description"), it.text("body"), skill.source, skill.owner.substringAfter("project=", ""), isNew = false)
    }

    suspend fun save(http: Http, draft: SkillDraft) {
        val json = JSONObject().put("description", draft.description.trim()).put("body", draft.body)
        if (draft.isNew) http.post(BASE, json.put("name", draft.name).put("layer", draft.source.key).putOpt("project", draft.project.takeIf(String::isNotEmpty)))
        else http.put(path(Skill(draft.name, source = draft.source, owner = owner("project", draft.project))), json)
    }

    /** Its folder goes to the Trash of the person's files. */
    suspend fun delete(http: Http, skill: Skill) = http.delete(path(skill))

    /** Stores the skills of a .zip [file]; gives their names. The server checks all of it first, and runs nothing. */
    suspend fun import(http: Http, file: Upload) =
        http.form("$BASE/import", "file", listOf(file)).objects("skills").map { it.getString("name") }

    /** One of the person's own skills as a .zip file. */
    fun parcel(skill: Skill) = Parcel("${skill.name}.zip", Http.path("$BASE/personal", skill.name) + "/export")

    private fun path(skill: Skill) = Http.path(BASE, skill.source.key, skill.name) + if (skill.owner.isEmpty()) "" else "?" + skill.owner

    private fun owner(kind: String, id: String) = if (id.isEmpty()) "" else "$kind=${Http.encode(id)}"

    private fun skill(json: JSONObject, project: String): Skill {
        val source = SkillSource.entries.find { it.key == json.text("layer") } ?: SkillSource.BUILTIN
        val name = { key: String -> json.optString("${key}_name").ifEmpty { json.optString("${key}_title") }.ifEmpty { json.text(key) } }
        return Skill(
            name = json.getString("name"),
            description = json.text("description"),
            source = source,
            from = when (source) { SkillSource.ADDON -> name("addon"); SkillSource.AGENT -> name("agent"); SkillSource.PLUGIN -> name("plugin"); else -> "" },
            owner = when (source) { SkillSource.ADDON -> owner("addon", json.text("addon")); SkillSource.AGENT -> owner("agent", json.text("agent")); SkillSource.PROJECT -> owner("project", project); else -> "" },
            editable = json.optBoolean("editable"),
            removable = json.optBoolean("editable") || json.optBoolean("removable"),
            state = when {
                broken(json) -> tr("Can't be read: {}", json.text("invalid"))
                replaced(json) -> tr("Not used: another skill of this name comes first")
                json.optBoolean("new") -> tr("New")
                else -> ""
            },
            broken = broken(json),
        )
    }
}
