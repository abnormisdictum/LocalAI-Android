package app.localchat.files

import android.webkit.MimeTypeMap
import app.localchat.chat.Chats
import app.localchat.core.Body
import app.localchat.core.Http
import app.localchat.core.ServerError
import app.localchat.core.Upload
import app.localchat.core.all
import app.localchat.core.changes
import app.localchat.core.objects
import app.localchat.core.optional
import app.localchat.core.saveTo
import app.localchat.core.start
import app.localchat.core.text
import app.localchat.core.texts
import app.localchat.core.tr
import app.localchat.projects.Projects
import java.io.File
import java.io.OutputStream
import java.io.Serializable
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

/**
 * A file or [folder] of the person's on the server. [path] starts at their home, which is "/".
 * [managed] names what LocalAI keeps there ("" for the person's own); [conflict] is the file it
 * is another version of, when two were saved at once; [version] counts its changes.
 */
data class Entry(
    val path: String,
    val name: String,
    val folder: Boolean,
    val size: Long = 0,
    val modified: String = "",
    val managed: String = "",
    val conflict: String = "",
    val version: Long = 0,
)

/** What a folder holds; [limit] is the largest file the server takes, in bytes (0 for any). */
data class Listing(val entries: List<Entry> = emptyList(), val limit: Long = 0) {
    /** The person's own, folders first, each by name. */
    val own = entries.filterNot { it.managed.isNotEmpty() && it.folder }.sortedWith(compareByDescending(Entry::folder).thenBy(String.CASE_INSENSITIVE_ORDER, Entry::name))

    /** The folders LocalAI made and uses. */
    val managed = entries.filter { it.managed.isNotEmpty() && it.folder }

    /** Whether something here has this [name] already; the server may not tell capitals apart. */
    fun has(name: String) = entries.any { it.name.equals(name, ignoreCase = true) }
}

/** Something the server gives as a file called [name], at its address [route]. */
data class Parcel(val name: String, val route: String) : Serializable

/** One thing that was done to a file: [kind] is create, write, move (from [from]) or delete. */
data class FileOp(val kind: String, val path: String, val from: String = "")

/** Changes made together, which can be undone as [rev]: by [kind] user, agent, upload or undo. */
data class Change(val rev: Long, val title: String, val kind: String, val at: String, val ops: List<FileOp>)

/** Something in the Trash, brought back or deleted for good as [rev]. */
data class Trashed(val rev: Long, val title: String, val at: String, val paths: List<String>)

/** Part of the Trash, newest first; [next] leads to the rest, null at the end. */
data class TrashPage(val items: List<Trashed> = emptyList(), val next: Long? = null)

/** How much is about to be deleted for good. */
data class Weight(val files: Int, val folders: Int, val bytes: Long)

/** A file or [folder] whose name matches a search, or a file that holds the words in [snippet] at [place] ("page 3", "line 12"). */
data class FileHit(val path: String, val folder: Boolean = false, val snippet: String = "", val place: String = "")

/** What a search in files found; [reading] documents are still being read by the server, so there may be more later. */
data class FileHits(val hits: List<FileHit>, val reading: Int = 0, val more: Boolean = false)

/** A folder someone shares with the person: their chats can use its files, here it can only be named. */
data class SharedFolder(val id: String, val name: String, val owner: String, val canWrite: Boolean)

/** What came of undoing: the files that changed since, which stop it ([clashes]), or nothing when it is done. */
data class Undone(val clashes: List<String> = emptyList())

/** An office document as the server reads it out; [cut] when only its start is given. */
sealed interface Paper {
    val cut: Boolean

    data class Tables(val sheets: List<Sheet>, override val cut: Boolean) : Paper

    data class Document(val blocks: List<Block>, override val cut: Boolean) : Paper

    data class Slides(val slides: List<Slide>, override val cut: Boolean) : Paper
}

data class Sheet(val name: String, val rows: List<List<String>>, val totalRows: Int)

/** A part of a document: a heading of some [level], an item of a list, a paragraph, or a table's [rows]. */
data class Block(val type: String, val text: String, val level: Int, val rows: List<List<String>>)

data class Slide(val number: Int, val title: String, val lines: List<String>, val notes: String)

/** How the app shows a file: by itself, or as the server reads it out ([PAPER]). [NONE] can only be saved or shared. */
enum class Look { IMAGE, PDF, SOUND, VIDEO, MARKDOWN, TEXT, PAPER, OBJECT, NONE }

/** The person's files on the server: LocalAI's /api/chats/files. */
object Files {
    const val HOME = "/"
    private const val BASE = "/api/chats/files"

    /** The most of a text file that is shown; more would only make the phone slow. */
    const val TEXT_LIMIT = 200 shl 10

    /** The largest file that is copied to the phone to look at it or to hand it to another app. */
    private const val COPY_LIMIT = 1L shl 30

    private val looks = mapOf(
        Look.IMAGE to "png jpg jpeg gif webp avif bmp heic heif",
        Look.PDF to "pdf",
        Look.SOUND to "mp3 wav ogg oga m4a flac opus aac",
        Look.VIDEO to "mp4 webm mov m4v mkv 3gp",
        Look.MARKDOWN to "md markdown",
        Look.OBJECT to "glb",
        Look.PAPER to "xlsx xlsm csv tsv docx pptx",
        Look.TEXT to "txt log json jsonl yaml yml toml ini conf cfg env xml html htm css scss js jsx ts tsx mjs py go rs kt kts java c h cc cpp hpp cs rb php sh bash zsh fish bat ps1 sql lua pl r swift dart scala gradle properties diff patch srt vtt tex rst svg gitignore dockerfile makefile",
    ).flatMap { (look, endings) -> endings.split(' ').map { it to look } }.toMap()

    /** What the server unpacks into a folder. */
    private val archive = Regex("\\.(zip|tar|tgz|tbz2?|txz|tzst|7z|rar|tar\\.(gz|bz2|xz|zst|lz4|br|sz|z))$", RegexOption.IGNORE_CASE)

    fun look(path: String) = looks[ending(path)] ?: Look.NONE

    fun isArchive(path: String) = archive.containsMatchIn(path)

    fun name(path: String) = path.trimEnd('/').substringAfterLast('/').ifEmpty { tr("Files") }

    fun parent(path: String) = path.trimEnd('/').substringBeforeLast('/').ifEmpty { HOME }

    fun inside(folder: String, name: String) = folder.trimEnd('/') + "/" + name

    /** The type other apps know a file by. */
    fun mime(path: String) = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ending(path)) ?: "application/octet-stream"

    /** "notes.TXT" gives "txt"; a name without a dot gives itself ("Makefile"). */
    private fun ending(path: String) = name(path).substringAfterLast('.').lowercase()

    /** Why a file in [folder] can't be called [name], or null when it can. */
    fun problem(name: String, folder: Listing): String? = when {
        name.isBlank() || name == "." || name == ".." -> tr("Give it a name.")
        '/' in name || '\\' in name -> tr("A name can't have / or \\ in it.")
        folder.has(name) -> tr("“{}” is already here.", name)
        else -> null
    }

    /** What stops working when the person deletes or renames [entry], one of LocalAI's own; null when nothing does. */
    fun loss(entry: Entry): String? = if (entry.managed.isEmpty()) null else when (entry.path) {
        "/LocalAI" -> tr("LocalAI forgets your persona, profile, shortcuts, Home layout and theme.")
        "/Chats" -> tr("Every chat loses its files: what you attached and what the assistant wrote there.")
        "/Projects" -> tr("Every project loses its files and memory.")
        "/LocalAI/persona.json" -> tr("The assistant loses its name and its instructions.")
        "/LocalAI/user.json" -> tr("The assistant forgets what you told it about you.")
        "/LocalAI/shortcuts.json" -> tr("The message box shows the default shortcuts again.")
        "/LocalAI/home.json" -> tr("Home loses its widgets.")
        "/LocalAI/ui.json" -> tr("Your theme, backgrounds, default model and pinned pages go back to the defaults.")
        "/LocalAI/defaults.json" -> tr("Your default models are forgotten.")
        else -> if (entry.folder && parent(entry.path) == HOME) tr("LocalAI made this folder and uses what is in it.") else null
    }

    suspend fun list(http: Http, folder: String): Listing = http.get(at("", folder)).let { json ->
        Listing(json.objects("entries").map(::entry), json.optLong("max_file_size"))
    }

    /**
     * Puts [file] into [folder], when it isn't over the server's [limit]. When its name is taken, it takes
     * the other's place ([replace]), or both stay and the new one gets another name. Gives its path.
     */
    suspend fun upload(http: Http, folder: String, file: Upload, limit: Long, replace: Boolean): String {
        check(limit == 0L || file.size <= limit) { tr("It is larger than your server takes ({} MB).", limit shr 20) }
        val path = inside(folder, file.name)
        return http.call("PUT", at("/content", path) + if (replace) "&overwrite=1" else "", Body.File(file), patience = Http.LONG) { answer ->
            runCatching { JSONObject(answer.bufferedReader().readText()).getString("path") }.getOrDefault(path)
        }
    }

    suspend fun makeFolder(http: Http, path: String) = http.post("$BASE/folders", JSONObject().put("path", path))

    /** Moves or renames a file or folder; gives the change, to undo it with. */
    suspend fun move(http: Http, from: String, to: String): Long =
        http.post("$BASE/move", JSONObject().put("from", from).put("to", to)).optLong("rev")

    /** Moves [path] to the Trash; gives the change, to undo it with, when the server's history has it already. */
    suspend fun delete(http: Http, path: String): Long? {
        http.delete(at("", path))
        return optional(null) { history(http, parent(path)).firstOrNull { change -> change.ops.any { it.kind == "delete" && it.path == path } }?.rev }
    }

    /** What was changed in a folder or a file, newest first. */
    suspend fun history(http: Http, path: String): List<Change> = http.get(at("/history", path) + "&limit=100").objects("entries").map { json ->
        Change(json.getLong("rev"), json.text("title"), json.text("kind"), json.text("at"), json.objects("ops").map { FileOp(it.text("kind"), it.text("path"), it.text("from")) })
    }

    /** Takes change [rev] back, also something in the Trash. Files changed since stop it, unless it may leave those as they are ([skip]). */
    suspend fun undo(http: Http, rev: Long, skip: Boolean = false): Undone = try {
        http.post("$BASE/undo", JSONObject().put("rev", rev).put("skip_conflicts", skip))
        Undone()
    } catch (refused: ServerError) {
        val clashes = refused.json?.optJSONArray("conflicts")
        if (refused.code != 409 || clashes == null) throw refused
        Undone(clashes.objects().map { it.text("path") })
    }

    /** How many things are in the Trash; null when the server can't say. */
    suspend fun trashCount(http: Http): Int? = try {
        http.get("$BASE/trash/count").optInt("count")
    } catch (unknown: ServerError) {
        null // it is still counting, or keeps no Trash
    }

    suspend fun trash(http: Http, after: Long? = null): TrashPage = http.get("$BASE/trash/entries?limit=50" + after?.let { "&before=$it" }.orEmpty()).let { json ->
        TrashPage(
            json.objects("entries").map { Trashed(it.getLong("rev"), it.text("title"), it.text("at"), it.texts("paths")) },
            json.optLong("next_cursor").takeIf { it > 0 },
        )
    }

    /** What deleting [rev] for good removes, or the whole Trash without one. */
    suspend fun weigh(http: Http, rev: Long?): Weight =
        http.get("$BASE/trash/preview" + rev?.let { "?rev=$it" }.orEmpty()).let { Weight(it.optInt("files"), it.optInt("folders"), it.optLong("bytes")) }

    /** Deletes [rev] for good, or the whole Trash without one. */
    suspend fun purge(http: Http, rev: Long?) = http.delete("$BASE/trash" + rev?.let { "/$it" }.orEmpty())

    suspend fun search(http: Http, words: String, folder: String): FileHits =
        http.get("$BASE/search?q=${Http.encode(words)}&path=${Http.encode(folder)}&limit=100").let { json ->
            FileHits(json.objects("hits").map(::hit), json.optInt("indexing"), json.optBoolean("limited"))
        }

    /** Unpacks an archive into a new folder beside it, and names that folder. */
    suspend fun unpack(http: Http, path: String): String = http.post("$BASE/extract", JSONObject().put("path", path)).text("dest")

    suspend fun shared(http: Http): List<SharedFolder> = http.get("/api/chats/shared-folders").objects("folders").map {
        SharedFolder(it.text("id"), it.text("name"), it.text("owner"), it.text("mode") == "write")
    }

    /** Says when the person's files changed: once connected, then each time the server tells. */
    fun changes(http: Http) = http.changes("/api/workspace/events")

    /** The start of a text file, and whether there is more. */
    suspend fun text(http: Http, path: String): Pair<String, Boolean> {
        val bytes = http.call("GET", at("/content", path)) { it.start(TEXT_LIMIT + 1) }
        val cut = bytes.size > TEXT_LIMIT
        // A letter cut in half at the end would show as a question mark.
        return bytes.decodeToString(0, minOf(bytes.size, TEXT_LIMIT)).let { if (cut) it.trimEnd('\uFFFD') else it } to cut
    }

    /** What [folder] holds; null when there is none. */
    suspend fun find(http: Http, folder: String): Listing? = try {
        list(http, folder)
    } catch (refused: ServerError) {
        if (refused.code == 404) null else throw refused
    }

    suspend fun has(http: Http, path: String) = entry(http, path) != null

    private suspend fun entry(http: Http, path: String) = find(http, parent(path))?.entries?.find { it.path == path }

    /** The whole text of a file the app keeps itself; null when there is none. */
    suspend fun read(http: Http, path: String): String? = try {
        http.call("GET", at("/content", path)) { it.all(OWN_LIMIT).decodeToString() }
    } catch (refused: ServerError) {
        if (refused.code == 404) null else throw refused
    }

    /**
     * Writes what [change] makes of the text file at [path] ("" while there is none). The server keeps both
     * when it was changed on the way, by a model or another phone: ours then goes, and is made again from the newest.
     */
    suspend fun change(http: Http, path: String, change: (String) -> String) {
        repeat(TRIES) {
            val base = entry(http, path)?.version // before the text, so a change between the two is noticed
            val text = if (base == null) "" else read(http, path).orEmpty()
            val next = change(text)
            if (next == text) return
            val saved = http.call("PUT", at("/content", path) + base?.let { "&base=$it" }.orEmpty(), Body.Text(next, "application/octet-stream")) { JSONObject(it.bufferedReader().readText()) }
            if (saved.text("conflict_of").isEmpty()) return
            http.delete(at("", saved.getString("path")))
        }
        error(tr("“{}” is being changed by something else on your server. Please try again.", name(path)))
    }

    private const val TRIES = 3

    /** The largest file the app keeps itself. */
    private const val OWN_LIMIT = 25 shl 20

    /** An office document's words and tables. */
    suspend fun paper(http: Http, path: String): Paper = paper(http.get(at("/preview", path)))

    fun paper(json: JSONObject): Paper {
        val cut = json.optBoolean("truncated")
        return when (json.text("kind")) {
            "table" -> Paper.Tables(json.objects("sheets").map { Sheet(it.text("name"), rows(it.optJSONArray("rows")), it.optInt("total_rows")) }, cut)
            "slides" -> Paper.Slides(
                json.objects("slides").map { slide -> Slide(slide.optInt("n"), slide.text("title"), slide.objects("lines").map { "    ".repeat(it.optInt("level")) + it.text("text") }, slide.text("notes")) },
                cut,
            )
            else -> Paper.Document(json.objects("blocks").map { Block(it.text("type"), it.text("text"), it.optInt("level"), rows(it.optJSONArray("rows"))) }, cut)
        }
    }

    /** Copies a file to [out], such as a place on the phone the person picked. */
    suspend fun save(http: Http, parcel: Parcel, out: () -> OutputStream) = http.call("GET", parcel.route, patience = Http.LONG) { from -> (out)().use { from.saveTo(it, Long.MAX_VALUE) } }

    /** The file at [path], to take out. */
    fun parcel(path: String) = Parcel(name(path), at("/content", path))

    /** Copies a file into the app's own [cache], to show it or hand it to another app; gone when the app next starts at the latest. */
    suspend fun borrow(http: Http, path: String, cache: File) = borrow(http, parcel(path), cache)

    suspend fun borrow(http: Http, parcel: Parcel, cache: File): File {
        val copy = File(File(borrowed(cache), UUID.randomUUID().toString()).apply { mkdirs() }, name(parcel.name))
        try {
            http.call("GET", parcel.route, patience = Http.LONG) { from -> (copy::outputStream)().use { from.saveTo(it, COPY_LIMIT) } }
        } catch (failure: Throwable) {
            giveBack(copy)
            throw failure
        }
        return copy
    }

    fun giveBack(copy: File) {
        copy.parentFile?.deleteRecursively()
    }

    /** Where [borrow] puts its copies; emptied when the app starts. */
    fun borrowed(cache: File) = File(cache, "borrowed")

    private fun at(what: String, path: String) = "$BASE$what?path=${Http.encode(path)}"

    private fun entry(json: JSONObject) = Entry(
        json.getString("path"), json.text("name"), json.text("kind") == "dir", json.optLong("size"),
        json.text("modified"), json.text("managed"), json.text("conflict_of"), json.optLong("version"),
    )

    private fun hit(json: JSONObject) = FileHit(
        path = "/" + json.text("path").trimStart('/'),
        folder = json.text("kind") == "dir",
        snippet = json.text("snippet").trim(),
        place = when {
            json.optInt("page") > 0 -> tr("page {}", json.optInt("page"))
            json.optInt("slide") > 0 -> tr("slide {}", json.optInt("slide"))
            json.text("sheet").isNotEmpty() -> tr("sheet {}", json.text("sheet"))
            json.optInt("line") > 0 -> tr("line {}", json.optInt("line"))
            else -> ""
        },
    )

    private fun rows(array: JSONArray?) = List(array?.length() ?: 0) { array!!.optJSONArray(it).texts() }
}
