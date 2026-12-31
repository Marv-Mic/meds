package mt.marvin.meds

import java.time.LocalDate
import java.time.LocalTime
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.util.Locale

/** How dates and schedules read on screen and in reminders. */
object Words {
    fun month(d: LocalDate, s: TextStyle = TextStyle.FULL): String = d.month.getDisplayName(s, Locale.ENGLISH)
    fun weekday(n: Int, s: TextStyle = TextStyle.SHORT): String = java.time.DayOfWeek.of(n).getDisplayName(s, Locale.ENGLISH)
    fun time(t: LocalTime) = "%02d:%02d".format(Locale.ROOT, t.hour, t.minute)

    /** "Wed 14 Apr", with the year when it isn't this one. */
    fun day(d: LocalDate, today: LocalDate) = "${weekday(d.dayOfWeek.value)} ${d.dayOfMonth} ${month(d, TextStyle.SHORT)}" + if (d.year == today.year) "" else " ${d.year}"

    fun near(d: LocalDate, today: LocalDate): String {
        val n = ChronoUnit.DAYS.between(today, d)
        return when {
            n == 0L -> "today"
            n == 1L -> "tomorrow"
            n == -1L -> "yesterday"
            n in 2..60 -> "in $n days"
            n > 60 -> "in ${ChronoUnit.MONTHS.between(today, d)} months"
            else -> "${-n} days ago"
        }
    }

    fun ordinal(n: Int) = "$n" + if (n in 11..13) "th" else when (n % 10) { 1 -> "st"; 2 -> "nd"; 3 -> "rd"; else -> "th" }

    /** What a reminder is about, seen from [today]: "On Sun 17 Jan, in 17 days, turns 30". Empty when there's nothing to add. */
    fun about(i: Item, event: LocalDate?, today: LocalDate): String {
        if (event == null) return ""
        val on = "${day(event, today)}, ${near(event, today)}"
        if (i.kind == Kind.BIRTHDAY) {
            val age = event.year - i.date!!.year
            val turns = if (i.date.year < i.from.year && age in 1..120) ", turns $age" else ""
            return (if (event == today) "Today" else on) + turns
        }
        if (i.lead == 0) return ""
        return if (i.what.isEmpty()) "For $on" else "${i.what}: $on"
    }

    fun span(i: Item): String = i.lead.toString() + " " + i.span.name.lowercase().let { if (i.lead == 1) it.dropLast(1) else it }

    fun schedule(i: Item, today: LocalDate): String {
        if (i.slots.isEmpty()) return "When needed"
        val often = when (i.kind) {
            Kind.DAYS -> if (i.every > 1) "Every other day, next " + (if (i.fallsOn(today)) "today" else "tomorrow")
                else if (i.days.size == 7) "Every day" else i.days.joinToString(" ") { weekday(it) }
            Kind.MONTH -> if (i.dom == 31) "Last day of every month" else "Every month on the " + ordinal(i.dom)
            Kind.YEAR -> "Every year, ${i.date!!.dayOfMonth} ${month(i.date)}"
            Kind.BIRTHDAY -> "${i.date!!.dayOfMonth} ${month(i.date)}"
            Kind.ONCE -> "Once, " + day(i.date!!, today)
        }
        val early = if (!i.dated || i.lead == 0) "" else ", ${span(i)} before" + if (i.both) " and on the day" else ""
        return often + early + ", " + if (EXACT in i.slots) time(i.at) else i.slots.joinToString(" and ").lowercase()
    }
}
