package app.localchat.phone

import android.Manifest
import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.net.Uri
import android.provider.AlarmClock
import android.provider.CalendarContract.Calendars
import android.provider.CalendarContract.Events
import android.provider.CalendarContract.Instances
import android.provider.ContactsContract.CommonDataKinds.Email
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.text.format.DateUtils
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.core.location.LocationManagerCompat
import androidx.core.os.CancellationSignal
import app.localchat.browser.describedAs
import app.localchat.browser.tool
import app.localchat.core.objects
import app.localchat.core.text
import app.localchat.core.tr
import java.time.Instant
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.time.format.FormatStyle
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject

/** What a chat may ask this phone for: each a switch of its own, with the [permissions] Android wants for it. */
enum class PhoneTool(private val words: String, private val more: String, vararg val permissions: String) {
    ALARMS("Alarms and timers", ""),
    CALENDAR("Calendar", "Read and add", Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR),
    CONTACTS("Contacts", "Look up only", Manifest.permission.READ_CONTACTS),
    LOCATION("Location", "Only while you ask", Manifest.permission.ACCESS_COARSE_LOCATION);

    val label get() = tr(words)
    val detail get() = tr(more)
}

/** Something done on this phone for a chat: [what], and the [chat] and time it was for. */
data class Deed(val what: String, val chat: String, val at: Long)

/** Which phone tools the person allows, and what was done lately. Kept on this phone only. */
class PhoneRules(private val context: Context) {
    private val kept = context.getSharedPreferences("phone_tools", Context.MODE_PRIVATE)

    /** The tools that are switched on, and that Android still permits. */
    fun allowed() = PhoneTool.entries.filter { kept.getBoolean(it.name, false) && permitted(it) }.toSet()

    fun permitted(tool: PhoneTool) = tool.permissions.all { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

    fun set(tool: PhoneTool, on: Boolean) = kept.edit { putBoolean(tool.name, on) }

    fun deeds(): List<Deed> = JSONArray(kept.getString(DEEDS, "[]")).objects().map { Deed(it.getString("what"), it.getString("chat"), it.getLong("at")) }

    fun note(deed: Deed) = kept.edit { putString(DEEDS, JSONArray((listOf(deed) + deeds()).take(MOST).map { JSONObject().put("what", it.what).put("chat", it.chat).put("at", it.at) }).toString()) }

    fun forget() = kept.edit { remove(DEEDS) }

    private companion object {
        const val DEEDS = "deeds"
        const val MOST = 20
    }
}

/** One thing the model asks of the phone, in the words of its card: [title], [detail] and the button's [yes]. [edits] are the parts the person may change. */
class PhoneAction(val tool: PhoneTool, val name: String, val args: JSONObject) {
    val title get() = when (name) {
        ALARM -> tr("Set an alarm")
        TIMER -> tr("Set a timer")
        ADD -> tr("Add to phone calendar")
        READ -> tr("Read your phone calendar")
        CONTACT -> tr("Look up a contact")
        else -> tr("Share where you are")
    }

    val yes get() = when (name) {
        ALARM, TIMER -> tr("Set it")
        ADD -> tr("Add")
        READ -> tr("Read")
        CONTACT -> tr("Look up")
        else -> tr("Share")
    }

    val detail get() = when (name) {
        ALARM -> listOf(args.text("time"), args.text("label"))
        TIMER -> listOf(DateUtils.formatElapsedTime(args.getLong("seconds")), args.text("label"))
        ADD -> listOf(args.text("title"), span(time("start"), time("end")), args.text("location"))
        READ -> listOf(span(time("from"), time("to")))
        CONTACT -> listOf(args.text("name"))
        else -> listOf(tr("Your approximate location goes to your server."))
    }.filter(String::isNotBlank).joinToString(" · ")

    /** The arguments the person can change before saying yes, each with its label; none for one that only looks something up. */
    val edits get() = when (name) {
        ALARM -> listOf("time" to tr("Time (hours:minutes)"), "label" to tr("Label"))
        TIMER -> listOf("seconds" to tr("Seconds"), "label" to tr("Label"))
        ADD -> listOf("title" to tr("Title"), "start" to tr("Starts"), "end" to tr("Ends"), "location" to tr("Place"))
        else -> emptyList()
    }

    /** This action with the person's [changes]; throws when they make no sense, like [of]. */
    fun changed(changes: Map<String, String>) = of(name, JSONObject(args.toString()).apply { changes.forEach { (key, value) -> put(key, value.trim()) } })

    fun time(key: String): LocalDateTime = LocalDateTime.parse(args.text(key).trim().replace(' ', 'T').removeSuffix("Z"))

    companion object {
        const val ALARM = "phone_set_alarm"
        const val TIMER = "phone_set_timer"
        const val ADD = "phone_add_event"
        const val READ = "phone_read_calendar"
        const val CONTACT = "phone_find_contact"
        const val WHERE = "phone_location"

        private val owners = mapOf(ALARM to PhoneTool.ALARMS, TIMER to PhoneTool.ALARMS, ADD to PhoneTool.CALENDAR, READ to PhoneTool.CALENDAR, CONTACT to PhoneTool.CONTACTS, WHERE to PhoneTool.LOCATION)

        fun owner(name: String) = owners[name]

        /** The action the model asks for; throws [IllegalArgumentException] with words for the model when something in [args] is missing or wrong. */
        fun of(name: String, args: JSONObject): PhoneAction = PhoneAction(requireNotNull(owners[name]) { "There is no tool $name." }, name, args).apply {
            fun moment(key: String) = try { time(key) } catch (_: DateTimeParseException) { throw IllegalArgumentException("$key must look like 2026-12-24T18:30.") }
            when (name) {
                ALARM -> require(runCatching { LocalTime.parse(args.text("time")) }.isSuccess) { "time must look like 07:30." }
                TIMER -> require((args.text("seconds").toLongOrNull() ?: 0) in 1..86_400) { "seconds must be a number from 1 to 86400." }
                ADD -> { require(args.text("title").isNotBlank()) { "title is missing." }; require(moment("start") <= moment("end")) { "The end is before the start." } }
                READ -> require(moment("to") > moment("from")) { "to must be after from." }
                CONTACT -> require(args.text("name").trim().length >= 2) { "name is missing." }
            }
        }

        private fun span(from: LocalDateTime, to: LocalDateTime): String {
            val time = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)
            val day = DateTimeFormatter.ofPattern("EEE d MMM")
            return "${day.format(from)}, ${time.format(from)} – " + if (from.toLocalDate() == to.toLocalDate()) time.format(to) else "${day.format(to)}, ${time.format(to)}"
        }

        /** What the model may be told it can do with [allowed]. */
        fun tools(allowed: Set<PhoneTool>) = listOf(
            tool(ALARM, "Set an alarm for the next time the clock shows this time.", "time" to "string" describedAs "24-hour clock, such as 07:30", "label" to "string" describedAs "What it is for", optional = setOf("label")),
            tool(TIMER, "Start a timer.", "seconds" to "integer" describedAs "How long", "label" to "string" describedAs "What it is for", optional = setOf("label")),
            tool(
                ADD, "Add an entry to the user's phone calendar.", "title" to "string" describedAs "What it is", "start" to "string" describedAs "Local time, such as 2026-12-24T18:30",
                "end" to "string" describedAs "Local time, such as 2026-12-24T19:30", "location" to "string" describedAs "Where", optional = setOf("location"),
            ),
            tool(READ, "Read the entries of the user's phone calendar in a span of time.", "from" to "string" describedAs "Local time, such as 2026-12-24T00:00", "to" to "string" describedAs "Local time"),
            tool(CONTACT, "Look up phone numbers and email addresses in the user's contacts.", "name" to "string" describedAs "All or part of the name"),
            tool(WHERE, "Ask where the user is now, roughly."),
        ).filter { owners[it.getJSONObject("function").getString("name")] in allowed }

        const val INSTRUCTIONS = "You can use the user's phone with the phone_ tools. Every call shows the user a card and waits for their yes; they may change it first, and the result says what was really done. If they say no, don't try another way. Never claim that something was done before its result says so."
    }
}

/** Does on this phone what the person said yes to. */
class PhoneHands(private val context: Context) {
    /** Carries out [action]; the result is what the model reads, with "done" in plain words. */
    suspend fun act(action: PhoneAction): JSONObject = when (action.name) {
        PhoneAction.ALARM -> {
            val time = LocalTime.parse(action.args.text("time"))
            clock(Intent(AlarmClock.ACTION_SET_ALARM).putExtra(AlarmClock.EXTRA_HOUR, time.hour).putExtra(AlarmClock.EXTRA_MINUTES, time.minute), action, tr("Set an alarm for {}", time))
        }
        PhoneAction.TIMER -> clock(Intent(AlarmClock.ACTION_SET_TIMER).putExtra(AlarmClock.EXTRA_LENGTH, action.args.text("seconds").toInt()), action, tr("Set a timer for {}", DateUtils.formatElapsedTime(action.args.text("seconds").toLong())))
        PhoneAction.ADD -> withContext(Dispatchers.IO) { add(action) }
        PhoneAction.READ -> withContext(Dispatchers.IO) { read(action) }
        PhoneAction.CONTACT -> withContext(Dispatchers.IO) { contact(action.args.text("name").trim()) }
        else -> where()
    }

    private fun done(words: String) = JSONObject().put("done", words)

    private fun failed(words: String) = JSONObject().put("error", words)

    /** The phone's own clock app keeps alarms and timers; it isn't opened for it. */
    private fun clock(intent: Intent, action: PhoneAction, words: String) = try {
        context.startActivity(intent.putExtra(AlarmClock.EXTRA_MESSAGE, action.args.text("label")).putExtra(AlarmClock.EXTRA_SKIP_UI, true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        done(words)
    } catch (_: ActivityNotFoundException) {
        failed(tr("This phone has no clock app that can do that."))
    }

    private fun millis(time: LocalDateTime) = time.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    private fun add(action: PhoneAction): JSONObject {
        val mayWrite = "${Calendars.CALENDAR_ACCESS_LEVEL} >= ${Calendars.CAL_ACCESS_CONTRIBUTOR} AND ${Calendars.VISIBLE} = 1"
        val calendar = context.contentResolver.query(Calendars.CONTENT_URI, arrayOf(Calendars._ID, Calendars.CALENDAR_DISPLAY_NAME), mayWrite, null, "${Calendars.IS_PRIMARY} DESC, ${Calendars._ID}")
            ?.use { if (it.moveToFirst()) it.getLong(0) to it.getString(1).orEmpty() else null } ?: return failed(tr("This phone has no calendar that can be written to."))
        val entry = ContentValues().apply {
            put(Events.CALENDAR_ID, calendar.first)
            put(Events.TITLE, action.args.text("title"))
            put(Events.DTSTART, millis(action.time("start")))
            put(Events.DTEND, millis(action.time("end")))
            put(Events.EVENT_TIMEZONE, ZoneId.systemDefault().id)
            put(Events.EVENT_LOCATION, action.args.text("location"))
        }
        context.contentResolver.insert(Events.CONTENT_URI, entry) ?: return failed(tr("The phone calendar didn't take it."))
        return done(tr("Added “{}”", action.args.text("title"))).put("when", action.detail).put("calendar", calendar.second)
    }

    private fun read(action: PhoneAction): JSONObject {
        val span = Instances.CONTENT_URI.buildUpon().also { ContentUris.appendId(it, millis(action.time("from"))); ContentUris.appendId(it, millis(action.time("to"))) }.build()
        val found = JSONArray()
        context.contentResolver.query(span, arrayOf(Instances.TITLE, Instances.BEGIN, Instances.END, Instances.ALL_DAY, Instances.EVENT_LOCATION), "${Instances.VISIBLE} = 1", null, Instances.BEGIN)?.use { row ->
            while (row.moveToNext() && found.length() < MOST) {
                val allDay = row.getInt(3) == 1
                // An all-day entry is kept in UTC, whatever the phone's zone is.
                fun moment(at: Int) = Instant.ofEpochMilli(row.getLong(at)).atZone(if (allDay) ZoneOffset.UTC else ZoneId.systemDefault()).toLocalDateTime()
                val entry = JSONObject().put("title", row.getString(0).orEmpty())
                if (allDay) entry.put("day", "${moment(1).toLocalDate()}").put("all_day", true) else entry.put("start", "${moment(1)}").put("end", "${moment(2)}")
                found.put(entry.putOpt("location", row.getString(4)?.ifBlank { null }))
            }
        }
        return done(tr("Read {} calendar entries", found.length())).put("entries", found)
    }

    private fun contact(name: String): JSONObject {
        val found = linkedMapOf<String, JSONObject>()
        fun look(filter: Uri, person: String, value: String, key: String) = context.contentResolver.query(Uri.withAppendedPath(filter, Uri.encode(name)), arrayOf(person, value), null, null, null)?.use { row ->
            while (row.moveToNext() && found.size < MOST_PEOPLE) found.getOrPut(row.getString(0).orEmpty()) { JSONObject().put("name", row.getString(0).orEmpty()) }.accumulate(key, row.getString(1))
        }
        look(Phone.CONTENT_FILTER_URI, Phone.DISPLAY_NAME, Phone.NUMBER, "phone")
        look(Email.CONTENT_FILTER_URI, Email.DISPLAY_NAME, Email.ADDRESS, "email")
        return done(if (found.isEmpty()) tr("Found no contact called “{}”", name) else tr("Looked up “{}” in contacts", name)).put("contacts", JSONArray(found.values))
    }

    @SuppressLint("MissingPermission") // The tool is only offered while Android permits it; a refusal in between is caught by who called.
    private suspend fun where(): JSONObject {
        val manager = context.getSystemService(LocationManager::class.java)
        val from = listOf(LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER).firstOrNull { it in manager.allProviders && manager.isProviderEnabled(it) } ?: return failed(tr("Location is switched off on this phone."))
        val place = withTimeoutOrNull(LOOK_MS) {
            suspendCancellableCoroutine<Location?> { waiting ->
                val stop = CancellationSignal()
                waiting.invokeOnCancellation { stop.cancel() }
                LocationManagerCompat.getCurrentLocation(manager, from, stop, ContextCompat.getMainExecutor(context)) { waiting.resume(it) }
            }
        } ?: return failed(tr("The phone couldn't tell where it is."))
        return done(tr("Shared the approximate location")).put("latitude", place.latitude).put("longitude", place.longitude).put("accuracy_metres", place.accuracy.toInt())
    }

    private companion object {
        const val MOST = 50
        const val MOST_PEOPLE = 10
        const val LOOK_MS = 30_000L
    }
}
