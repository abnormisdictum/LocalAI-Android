package app.localchat.connections

import androidx.compose.runtime.key
import app.localchat.core.Body
import app.localchat.core.Http
import app.localchat.core.all
import app.localchat.core.objects
import app.localchat.core.text
import app.localchat.core.tr
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

/** An add-on of the server, as [state] (running, starting, failed or stopped) says it is now. */
class Addon(json: JSONObject) {
    val id = json.text("id")
    val title = json.text("localizedTitle").ifEmpty { json.text("title").ifEmpty { json.text("name") } }
    val about = json.text("localizedDescription").ifEmpty { json.text("description") }
    val version = json.text("version")
    val state = json.text("state")
    val generation = json.optLong("generation")
    /** Its own page on LocalAI's web page. */
    val page = json.text("mainPage")
    val tools = json.optInt("toolCount")
    val update = json.text("update").isNotEmpty()
    val canStart = json.optJSONObject("admin")?.optBoolean("canStart") == true
    val canStop = json.optJSONObject("admin")?.let { it.optBoolean("canStop") && !it.optBoolean("required") } == true
    /** What the server is doing with it now, such as "upgrade". */
    val doing = json.optJSONObject("operation")?.text("kind").orEmpty()

    val shown get() = when {
        doing.isNotEmpty() -> mapOf("install" to tr("Installing"), "upgrade" to tr("Updating"), "enable" to tr("Starting"), "disable" to tr("Stopping"), "uninstall" to tr("Removing"))[doing] ?: doing
        else -> mapOf("running" to tr("Running"), "starting" to tr("Starting"), "failed" to tr("Failed"), "stopped" to tr("Off"))[state] ?: state
    }
}

/** An add-on in the libraries the server knows. */
class Offer(json: JSONObject) {
    val id = json.text("id").ifEmpty { json.text("addonId") }
    private val words = json.optJSONObject("ui")
    private val language = Locale.getDefault().language
    val title = words?.optJSONObject("titles")?.text(language).orEmpty().ifEmpty { json.text("name").ifEmpty { id } }
    val about = words?.optJSONObject("descriptions")?.text(language).orEmpty().ifEmpty { json.text("description").ifEmpty { words?.text("description").orEmpty() } }
    val version = json.text("version")
    val official = json.optBoolean("official")
    val needs = json.text("setup")
}

/** An entry of the calendar add-on. */
class Event(json: JSONObject) {
    val title = json.text("title")
    val start = json.text("start")
    val allDay = json.optBoolean("allDay")
    val place = json.text("place")
}

/** A choice the add-on lets each person make, and when it reminds them. */
class AddonChoice(val name: String, val value: String)

/** The server's add-ons (/api/addons). Installing, updating and settings it takes from its own web page only. */
object Addons {
    const val CALENDAR = "calendar"
    private const val BASE = "/api/addons"

    suspend fun list(http: Http) = http.get(Http.query("$BASE/apps", "lang" to Locale.getDefault().toLanguageTag())).objects("apps").map(::Addon)

    suspend fun turn(http: Http, addon: Addon, on: Boolean) =
        http.post(Http.path(BASE, "apps", addon.id, if (on) "start" else "stop"), JSONObject().put("operationId", operation()).put("generation", addon.generation))

    /** Asks the owner of the add-ons for [action]; each ask has an id of its own. */
    private suspend fun ask(http: Http, action: String, arguments: JSONObject, addon: Addon? = null) =
        http.post("$BASE/dispatch", JSONObject().put("operationId", operation()).put("addonId", addon?.id.orEmpty()).put("generation", addon?.generation ?: 0).put("action", action).put("arguments", arguments)).optJSONObject("payload") ?: JSONObject()

    private fun operation() = UUID.randomUUID().toString()

    /** Searches the libraries for [words] (administrators only). */
    suspend fun find(http: Http, words: String) = ask(http, "catalog-search", JSONObject().put("text", words).put("kind", "addon").put("sourceId", "").put("offset", 0).put("limit", 50)).objects("releases").map(::Offer)

    /** What is on the [calendar] add-on in the coming [days], in time order; what is over today is left out. */
    suspend fun events(http: Http, calendar: Addon, days: Long = 7): List<Event> {
        val now = LocalDateTime.now()
        val span = JSONObject().put("tool", "events-list").put("from", "${now.toLocalDate()}").put("to", "${now.toLocalDate().plusDays(days)}").put("zone", ZoneId.systemDefault().id)
        return ask(http, "read", span, calendar).objects("events").map(::Event).filter { it.allDay || (moment(it.start) ?: now) >= now }
    }

    /** The time of the day an event's [start] shows; null for a day alone. */
    fun moment(start: String): LocalDateTime? = runCatching { OffsetDateTime.parse(start).atZoneSameInstant(ZoneId.systemDefault()).toLocalDateTime() }.recoverCatching { LocalDateTime.parse(start) }.getOrNull()

    /** The new version of [id], "" when there is none. */
    suspend fun update(http: Http, id: String) = http.get(Http.path(BASE, id, "update")).let { if (it.optBoolean("available")) it.text("candidateVersion") else "" }

    suspend fun choices(http: Http, id: String) = http.get(Http.path(BASE, id, "user-settings")).objects("settings").map { AddonChoice(words(it.text("key")), words(it.text("value"))) }

    /** When the add-on reminds the person of what is in it, in words; "" when it reminds of nothing. */
    suspend fun reminders(http: Http, id: String): String {
        val resource = http.get(Http.query("$BASE/resources", "addonId" to id)).objects("resources").firstOrNull()?.text("id") ?: return ""
        val set = http.get(Http.path(BASE, id, "reminders", resource))
        val at = listOfNotNull(tr("At the time").takeIf { set.optBoolean("atTime") }, set.optInt("leadMinutes").takeIf { it > 0 }?.let { lead(it) }, set.text("summaryAt").takeIf { set.optBoolean("summary") }?.let { tr("a summary at {}", it) })
        val to = listOfNotNull(tr("this app's inbox").takeIf { set.optBoolean("inbox") }) + set.objects("connections").map { it.text("name") }
        return listOf(at.joinToString(", ").ifEmpty { tr("Off") }, if (at.isEmpty()) "" else to.joinToString(" ${tr("and")} ")).filter(String::isNotBlank).joinToString(" · ")
    }

    private fun lead(minutes: Int) = if (minutes % 60 == 0) (minutes / 60).let { if (it == 1) tr("1 hour before") else tr("{} hours before", it) } else tr("{} minutes before", minutes)

    /** A key such as "week-start" as words. */
    private fun words(key: String) = key.replace('-', ' ').replaceFirstChar(Char::uppercase)

    /** The add-ons the person keeps at hand. */
    suspend fun pins(http: Http): List<String> = http.call("GET", "$BASE/pins", read = { it.reader().readText() }).let { JSONArray(it) }.let { all -> List(all.length(), all::getString) }

    suspend fun pin(http: Http, id: String, on: Boolean) {
        val pins = pins(http)
        http.call("PUT", "$BASE/pins", Body.Json(JSONArray(if (on) (pins + id).distinct() else pins - id)), read = {})
    }
}
