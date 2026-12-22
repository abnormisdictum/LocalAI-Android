package app.localchat.automations

import app.localchat.core.tr
import java.io.Serializable
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** How often an automation runs, in the choices of LocalAI's own web interface; [CRON] is any other schedule, as the server writes it. */
enum class Repeat(private val words: String) {
    DAILY("Every day"), WEEKDAYS("Weekdays"), WEEKLY("Weekly"), ONCE("Once"), MONTHLY("Monthly"), HOURS("Every few hours"), MINUTES("Every few minutes"), CRON("Advanced");

    val label get() = tr(words)
}

/** When an automation runs, as its form shows it; [text] is the server's words for it. Each [Repeat] uses only its own parts. */
data class Schedule(
    val repeat: Repeat = Repeat.DAILY,
    val time: String = "08:00",
    val days: Set<String> = setOf("mon"),
    val dayOfMonth: Int = 1,
    val date: String = "",
    val hours: Int = 1,
    val minutes: Int = 30,
    val cron: String = "",
) : Serializable {
    val text
        get() = when (repeat) {
            Repeat.DAILY -> "daily $time"
            Repeat.WEEKDAYS -> "weekdays $time"
            Repeat.WEEKLY -> "weekly ${DAYS.filter(days::contains).joinToString(",")} $time"
            Repeat.ONCE -> "once $date $time"
            Repeat.MONTHLY -> "monthly $dayOfMonth $time"
            Repeat.HOURS -> if (hours == 1) "0 * * * *" else "0 */$hours * * *"
            Repeat.MINUTES -> "*/$minutes * * * *"
            Repeat.CRON -> cron.trim()
        }

    /** What is still missing, in words; null when it can be asked of the server. */
    val problem
        get() = when {
            repeat == Repeat.WEEKLY && days.isEmpty() -> tr("Choose at least one day.")
            repeat == Repeat.ONCE && date.isEmpty() -> tr("Choose the date.")
            repeat == Repeat.CRON && cron.isBlank() -> tr("Write the schedule.")
            else -> null
        }

    companion object {
        val DAYS = listOf("mon", "tue", "wed", "thu", "fri", "sat", "sun")
        val HOURS = listOf(1, 2, 3, 4, 6, 8, 12)
        val MINUTES = listOf(5, 10, 15, 20, 30)

        /** The form of the server's [text]. What a choice wouldn't write back the same way stays as it is, under [Repeat.CRON]. */
        fun of(text: String): Schedule {
            val words = text.trim().split(' ')
            val time = words.last()
            val read = when (words.first()) {
                "daily" -> Schedule(Repeat.DAILY, time)
                "weekdays" -> Schedule(Repeat.WEEKDAYS, time)
                "weekly" -> Schedule(Repeat.WEEKLY, time, days = words.getOrElse(1) { "" }.split(',').toSet())
                "once" -> Schedule(Repeat.ONCE, time, date = words.getOrElse(1) { "" })
                "monthly" -> Schedule(Repeat.MONTHLY, time, dayOfMonth = words.getOrNull(1)?.toIntOrNull() ?: 0)
                "0" -> Schedule(Repeat.HOURS, hours = words.getOrElse(1) { "" }.let { if (it == "*") 1 else it.removePrefix("*/").toIntOrNull() ?: 0 })
                else -> Schedule(Repeat.MINUTES, minutes = words.first().removePrefix("*/").toIntOrNull() ?: 0)
            }
            val offered = (read.repeat != Repeat.HOURS || read.hours in HOURS) && (read.repeat != Repeat.MINUTES || read.minutes in MINUTES)
            return if (offered && read.text == text.trim()) read else Schedule(Repeat.CRON, cron = text)
        }
    }
}

/** An ISO-8601 [time] on this phone's clock and in its words, such as "Today 08:00" or "Wed 23 Dec 08:00"; "" when there is none. */
fun moment(time: String, today: LocalDate = LocalDate.now(), zone: ZoneId = ZoneId.systemDefault()): String {
    val at = runCatching { OffsetDateTime.parse(time).atZoneSameInstant(zone) }.getOrNull() ?: return ""
    val day = when (val date = at.toLocalDate()) {
        today -> tr("Today")
        today.plusDays(1) -> tr("Tomorrow")
        today.minusDays(1) -> tr("Yesterday")
        else -> date.format(DateTimeFormatter.ofPattern(if (date.year == today.year) "EEE d MMM" else "d MMM yyyy"))
    }
    return "$day " + at.format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT))
}
