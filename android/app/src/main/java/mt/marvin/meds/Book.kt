package mt.marvin.meds

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.YearMonth
import java.time.temporal.ChronoUnit

const val ANY = "Any time"
/** Alarm and notification numbers follow this order, so only add at the end. */
val SLOTS = listOf("Morning", "Afternoon", "Evening", ANY)
/** Stands alone: the item has its own clock time, in [Item.at]. */
const val EXACT = "Exact time"

/** DAYS covers every day, every other day and chosen weekdays. The rest go by [Item.date] or [Item.dom]. */
enum class Kind { DAYS, MONTH, YEAR, ONCE, BIRTHDAY }
enum class Span { DAYS, WEEKS, MONTHS }

/** One thing on the list. No slots means "when needed". It counts from [from] until the day before [to]. */
data class Item(
    val id: Int, val name: String, val note: String, val slots: List<String>,
    val days: List<Int>, val from: LocalDate, val to: LocalDate? = null,
    /** 2 = every other day, counted from [start]. 1 = go by [days]. */
    val every: Int = 1, val start: LocalDate = from,
    val kind: Kind = Kind.DAYS,
    /** Day of the month; 31 is the last day of a shorter month. */
    val dom: Int = 1,
    val date: LocalDate? = null,
    /** Remind this much before the date; 0 = on the day. [both] = then also on the day. */
    val lead: Int = 0, val span: Span = Span.MONTHS, val both: Boolean = false,
    /** What happens on the date, such as "Licence expires". */
    val what: String = "",
    val at: LocalTime = LocalTime.of(9, 0),
) {
    val dated get() = kind != Kind.DAYS && slots.isNotEmpty()
    val title get() = if (kind != Kind.BIRTHDAY) name else name + if (name.endsWith("s")) "' birthday" else "'s birthday"

    private fun minusLead(d: LocalDate) = when (span) {
        Span.DAYS -> d.minusDays(lead.toLong())
        Span.WEEKS -> d.minusWeeks(lead.toLong())
        Span.MONTHS -> d.minusMonths(lead.toLong())
    }

    private fun plusLead(d: LocalDate) = when (span) {
        Span.DAYS -> d.plusDays(lead.toLong())
        Span.WEEKS -> d.plusWeeks(lead.toLong())
        Span.MONTHS -> d.plusMonths(lead.toLong())
    }

    /** Reminder days from [a] to [b], for items that go by date. */
    fun turns(a: LocalDate, b: LocalDate): List<Turn> {
        if (!dated) return emptyList()
        // Month lengths can shift the way back by up to three days.
        val end = plusLead(b).plusDays(4)
        val base = date ?: from
        val events = when (kind) {
            Kind.ONCE -> listOf(base)
            Kind.MONTH -> generateSequence(YearMonth.from(a)) { it.plusMonths(1) }.takeWhile { it <= YearMonth.from(end) }
                .map { it.atDay(minOf(dom, it.lengthOfMonth())) }.toList()
            else -> (a.year..end.year).map { base.withYear(it) }
        }
        return events.filter { it >= from }.flatMap { e ->
            // If the early moment has already gone by when it is added, remind straight away.
            val early = maxOf(minusLead(e), from)
            if (lead > 0 && both && early != e) listOf(Turn(early, e), Turn(e, e)) else listOf(Turn(early, e))
        }.filter { it.day in a..b }.distinctBy { it.day }.sortedBy { it.day }
    }

    fun next(after: LocalDate): Turn? = turns(after, after.plusYears(5)).firstOrNull()

    /** Counts calendar days, so months, years and clock changes don't shift it. */
    fun fallsOn(d: LocalDate) = when {
        slots.isEmpty() -> every == 1 && d.dayOfWeek.value in days
        dated -> turns(d, d).isNotEmpty()
        every > 1 -> Math.floorMod(ChronoUnit.DAYS.between(start, d), every.toLong()) == 0L
        else -> d.dayOfWeek.value in days
    }

    fun sameSchedule(o: Item) = slots == o.slots && kind == o.kind && when {
        slots.isEmpty() -> true
        kind == Kind.DAYS -> every == o.every && if (every > 1) fallsOn(o.start) else days == o.days
        else -> (if (kind == Kind.MONTH) dom == o.dom else date == o.date) && lead == o.lead && (lead == 0 || span == o.span && both == o.both)
    }
}

/** A day to be reminded, and the date it is about. */
data class Turn(val day: LocalDate, val event: LocalDate)

/** One line on a day's checklist. */
data class Due(val item: Item, val slot: String, val day: LocalDate, val event: LocalDate? = null) { val key get() = "${item.id}|$slot" }

/** The whole list and history. Plain logic with no Android in it, so it can be tested. */
class Book {
    val items = mutableListOf<Item>()
    /** Per day: "id|slot" to when it was ticked: "08:05" on the day itself, "2027-01-03 08:05" on a later day, "" if not known. */
    private val ticks = sortedMapOf<LocalDate, MutableMap<String, String>>()
    /** Per day: item id to the times of each "when needed" count. */
    private val extra = sortedMapOf<LocalDate, MutableMap<Int, MutableList<String>>>()
    var remind = true
    val times = SLOTS.zip(listOf(LocalTime.of(8, 0), LocalTime.of(14, 0), LocalTime.of(20, 0), LocalTime.of(20, 0))).toMap().toMutableMap()

    private fun open(d: LocalDate) = items.filter { it.from <= d && (it.to == null || d < it.to) }
    private fun lines(i: Item, t: Turn?, d: LocalDate) = i.slots.map { Due(i, it, d, t?.event) }

    fun due(d: LocalDate): List<Due> = open(d).filter { it.slots.isNotEmpty() && it.fallsOn(d) }
        .flatMap { i -> lines(i, i.turns(d, d).firstOrNull(), d) }.sortedWith(compareBy({ timeOf(it.item, it.slot) }, { SLOTS.indexOf(it.slot) }))
    fun asNeeded(d: LocalDate) = open(d).filter { it.slots.isEmpty() && it.fallsOn(d) }
    fun tickedAt(x: Due): String? = ticks[x.day]?.get(x.key)
    /** Done and total for a day. */
    fun score(d: LocalDate): Pair<Int, Int> = due(d).let { l -> l.count { tickedAt(it) != null } to l.size }
    fun timeOf(i: Item, slot: String): LocalTime = if (slot == EXACT) i.at else times.getValue(slot)

    /** Monthly, yearly and one-off items from before [today] that are still open, or were ticked off today. */
    fun late(today: LocalDate): List<Due> = open(today).filter { it.dated }.flatMap { i ->
        val t = i.turns(i.from, today.minusDays(1)).lastOrNull()
        // The early notice makes way once the day itself has its own line.
        if (t == null || (t.day < t.event && i.both && t.event <= today)) emptyList()
        else lines(i, t, t.day).filter { x -> tickedAt(x).let { it == null || it.startsWith(today.toString()) } }
    }

    /** Everything still unticked that belongs on [today]'s list. */
    fun left(today: LocalDate) = (late(today) + due(today)).filter { tickedAt(it) == null }
    fun left(today: LocalDate, slot: String) = left(today).filter { it.slot == slot }

    /** A one-off that is over and done. */
    fun finished(i: Item, today: LocalDate): Boolean {
        if (i.kind != Kind.ONCE || !i.dated || i.next(today.plusDays(1)) != null) return false
        val t = i.turns(i.from, today).lastOrNull() ?: return true
        return lines(i, t, t.day).all { tickedAt(it) != null }
    }

    private fun stamp(d: LocalDate, now: LocalDateTime): String {
        val t = "%02d:%02d".format(java.util.Locale.ROOT, now.hour, now.minute)
        return if (d == now.toLocalDate()) t else "${now.toLocalDate()} $t"
    }

    fun tick(x: Due, on: Boolean, now: LocalDateTime) {
        val m = ticks.getOrPut(x.day) { mutableMapOf() }
        if (on) m.putIfAbsent(x.key, stamp(x.day, now)) else m.remove(x.key)
    }

    fun counts(d: LocalDate, id: Int): List<String> = extra[d]?.get(id).orEmpty()
    fun addCount(d: LocalDate, id: Int, now: LocalDateTime) {
        extra.getOrPut(d) { mutableMapOf() }.getOrPut(id) { mutableListOf() }.add(stamp(d, now).takeIf { it.length == 5 } ?: "")
    }
    fun removeCount(d: LocalDate, id: Int) { extra[d]?.get(id)?.let { if (it.isNotEmpty()) it.removeAt(it.lastIndex) } }

    /** Adds an item (id 0) or changes one. A new schedule starts today, so past days keep their old score. */
    fun save(m: Item, today: LocalDate) {
        val next = (items.maxOfOrNull { it.id } ?: 0) + 1
        val i = items.indexOfFirst { it.id == m.id }
        if (i < 0) { items += m.copy(id = next, from = today, to = null); return }
        val old = items[i]
        if (old.from == today || old.sameSchedule(m)) {
            items[i] = m.copy(from = old.from, to = old.to)
            countsToTick(today, old, items[i])
            return
        }
        items[i] = old.copy(to = today)
        items.add(i + 1, m.copy(id = next, from = today, to = null))
        ticks[today]?.let { t -> for (s in m.slots) t["${old.id}|$s"]?.let { t["$next|$s"] = it } }
        extra[today]?.let { e -> e[old.id]?.let { e[next] = it.toMutableList() } }
        countsToTick(today, old, items[i + 1])
    }

    /** An item that was "when needed" and now has a schedule: a count already logged that day becomes its tick. */
    private fun countsToTick(d: LocalDate, old: Item, new: Item) {
        if (old.slots.isNotEmpty() || new.slots.size != 1) return
        val at = counts(d, old.id).lastOrNull() ?: return
        ticks.getOrPut(d) { mutableMapOf() }.putIfAbsent("${new.id}|${new.slots[0]}", at)
    }

    fun remove(id: Int, today: LocalDate) {
        val i = items.indexOfFirst { it.id == id }
        if (i < 0) return
        if (items[i].from == today) items.removeAt(i) else items[i] = items[i].copy(to = today)
    }

    fun current(today: LocalDate) = items.filter { it.to == null && !finished(it, today) }

    /** Next time each used time of day should be checked. */
    fun nextAlarms(now: LocalDateTime): Map<String, LocalDateTime> {
        if (!remind) return emptyMap()
        val used = current(now.toLocalDate()).flatMap { it.slots }.toSet()
        return SLOTS.filter { it in used }.associateWith { upcoming(times.getValue(it), now) }
    }

    /** The same for items with their own clock time, by item id. */
    fun nextExact(now: LocalDateTime): Map<Int, LocalDateTime> =
        if (!remind) emptyMap() else current(now.toLocalDate()).filter { EXACT in it.slots }.associate { it.id to upcoming(it.at, now) }

    private fun upcoming(t: LocalTime, now: LocalDateTime) = now.toLocalDate().atTime(t).let { if (it > now) it else it.plusDays(1) }

    fun toJson(): String = JSONObject().apply {
        put("v", 3)
        put("remind", remind)
        put("times", JSONObject(times.mapValues { it.value.toString() }))
        // The keys "meds" and "dose" stay from when this app was called Meds.
        put("meds", JSONArray(items.map { m ->
            JSONObject().put("id", m.id).put("name", m.name).put("dose", m.note).put("slots", JSONArray(m.slots))
                .put("days", JSONArray(m.days)).put("from", m.from.toString()).put("to", m.to?.toString() ?: "")
                .put("every", m.every).put("start", m.start.toString())
                .put("kind", m.kind.name).put("dom", m.dom).put("date", m.date?.toString() ?: "").put("lead", m.lead)
                .put("span", m.span.name).put("both", m.both).put("what", m.what).put("at", m.at.toString())
        }))
        put("ticks", JSONObject().also { o -> ticks.forEach { (d, t) -> if (t.isNotEmpty()) o.put(d.toString(), JSONObject(t.toMap())) } })
        put("extra", JSONObject().also { o ->
            extra.forEach { (d, e) ->
                val day = JSONObject()
                e.forEach { (id, l) -> if (l.isNotEmpty()) day.put(id.toString(), JSONArray(l)) }
                if (day.length() > 0) o.put(d.toString(), day)
            }
        })
    }.toString()

    companion object {
        fun fromJson(s: String): Book = Book().apply {
            val o = JSONObject(s)
            remind = o.getBoolean("remind")
            o.getJSONObject("times").let { t -> for (k in SLOTS) if (t.has(k)) times[k] = LocalTime.parse(t.getString(k)) }
            val a = o.getJSONArray("meds")
            for (i in 0 until a.length()) {
                val m = a.getJSONObject(i)
                val sl = m.getJSONArray("slots")
                val dy = m.getJSONArray("days")
                val from = LocalDate.parse(m.getString("from"))
                fun day(k: String) = m.optString(k).ifEmpty { null }?.let(LocalDate::parse)
                // Everything after "to" is missing in files from older builds.
                items += Item(m.getInt("id"), m.getString("name"), m.getString("dose"),
                    List(sl.length()) { sl.getString(it) }, List(dy.length()) { dy.getInt(it) },
                    from, day("to"), m.optInt("every", 1), day("start") ?: from,
                    Kind.valueOf(m.optString("kind").ifEmpty { "DAYS" }), m.optInt("dom", 1), day("date"), m.optInt("lead", 0),
                    Span.valueOf(m.optString("span").ifEmpty { "MONTHS" }), m.optBoolean("both"), m.optString("what"),
                    LocalTime.parse(m.optString("at").ifEmpty { "09:00" }))
            }
            val t = o.getJSONObject("ticks")
            for (d in t.keys()) {
                val day = t.getJSONObject(d)
                ticks[LocalDate.parse(d)] = mutableMapOf<String, String>().also { for (k in day.keys()) it[k] = day.getString(k) }
            }
            val e = o.getJSONObject("extra")
            for (d in e.keys()) {
                val day = e.getJSONObject(d)
                extra[LocalDate.parse(d)] = mutableMapOf<Int, MutableList<String>>().also {
                    for (k in day.keys()) { val l = day.getJSONArray(k); it[k.toInt()] = MutableList(l.length()) { n -> l.getString(n) } }
                }
            }
            // Before build 4, leaving the time empty meant "when needed". With set days it was really "any time".
            if (o.optInt("v", 1) < 2) for (i in items.indices) {
                val m = items[i]
                if (m.slots.isNotEmpty() || (m.every == 1 && m.days.size == 7)) continue
                items[i] = m.copy(slots = listOf(ANY))
                for (d in extra.keys) countsToTick(d, m, items[i])
            }
        }
    }
}
