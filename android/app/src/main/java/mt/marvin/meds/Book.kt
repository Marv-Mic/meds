package mt.marvin.meds

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.ChronoUnit

const val ANY = "Any time"
/** Alarm and notification numbers follow this order, so only add at the end. */
val SLOTS = listOf("Morning", "Afternoon", "Evening", ANY)

/** One thing on the list. No slots means "when needed". It counts from [from] until the day before [to]. */
data class Med(
    val id: Int, val name: String, val dose: String, val slots: List<String>,
    val days: List<Int>, val from: LocalDate, val to: LocalDate? = null,
    /** 2 = every other day, counted from [start]. 1 = go by [days]. */
    val every: Int = 1, val start: LocalDate = from,
) {
    /** Counts calendar days, so months, years and clock changes don't shift it. */
    fun fallsOn(d: LocalDate) =
        if (every > 1) Math.floorMod(ChronoUnit.DAYS.between(start, d), every.toLong()) == 0L else d.dayOfWeek.value in days

    fun sameSchedule(o: Med) = slots == o.slots && every == o.every && if (every > 1) fallsOn(o.start) else days == o.days
}

data class Due(val med: Med, val slot: String) { val key get() = "${med.id}|$slot" }

/** The whole list and history. Plain logic with no Android in it, so it can be tested. */
class Book {
    val meds = mutableListOf<Med>()
    /** Per day: "id|slot" to the time it was ticked ("" when ticked on a later day). */
    private val ticks = sortedMapOf<LocalDate, MutableMap<String, String>>()
    /** Per day: item id to the times of each as-needed dose. */
    private val extra = sortedMapOf<LocalDate, MutableMap<Int, MutableList<String>>>()
    var remind = true
    val times = SLOTS.zip(listOf(LocalTime.of(8, 0), LocalTime.of(14, 0), LocalTime.of(20, 0), LocalTime.of(20, 0))).toMap().toMutableMap()

    fun active(d: LocalDate) = meds.filter { it.from <= d && (it.to == null || d < it.to) && it.fallsOn(d) }
    fun due(d: LocalDate): List<Due> = SLOTS.flatMap { s -> active(d).filter { s in it.slots }.map { Due(it, s) } }
    fun asNeeded(d: LocalDate) = active(d).filter { it.slots.isEmpty() }
    fun tickedAt(d: LocalDate, x: Due): String? = ticks[d]?.get(x.key)
    fun pending(d: LocalDate, slot: String) = due(d).filter { it.slot == slot && tickedAt(d, it) == null }
    /** Taken and total for a day. */
    fun score(d: LocalDate): Pair<Int, Int> = due(d).let { l -> l.count { tickedAt(d, it) != null } to l.size }

    private fun stamp(d: LocalDate, now: LocalDateTime) =
        if (d == now.toLocalDate()) "%02d:%02d".format(java.util.Locale.ROOT, now.hour, now.minute) else ""

    fun tick(d: LocalDate, x: Due, on: Boolean, now: LocalDateTime) {
        val m = ticks.getOrPut(d) { mutableMapOf() }
        if (on) m.putIfAbsent(x.key, stamp(d, now)) else m.remove(x.key)
    }

    fun doses(d: LocalDate, id: Int): List<String> = extra[d]?.get(id).orEmpty()
    fun addDose(d: LocalDate, id: Int, now: LocalDateTime) {
        extra.getOrPut(d) { mutableMapOf() }.getOrPut(id) { mutableListOf() }.add(stamp(d, now))
    }
    fun removeDose(d: LocalDate, id: Int) { extra[d]?.get(id)?.let { if (it.isNotEmpty()) it.removeAt(it.lastIndex) } }

    /** Adds an item (id 0) or changes one. A new schedule starts today, so past days keep their old score. */
    fun save(m: Med, today: LocalDate) {
        val next = (meds.maxOfOrNull { it.id } ?: 0) + 1
        val i = meds.indexOfFirst { it.id == m.id }
        if (i < 0) { meds += m.copy(id = next, from = today, to = null); return }
        val old = meds[i]
        if (old.from == today || old.sameSchedule(m)) {
            meds[i] = old.copy(name = m.name, dose = m.dose, slots = m.slots, days = m.days, every = m.every, start = m.start)
            dosesToTick(today, old, meds[i])
            return
        }
        meds[i] = old.copy(to = today)
        meds.add(i + 1, m.copy(id = next, from = today, to = null))
        ticks[today]?.let { t -> for (s in m.slots) t["${old.id}|$s"]?.let { t["$next|$s"] = it } }
        extra[today]?.let { e -> e[old.id]?.let { e[next] = it.toMutableList() } }
        dosesToTick(today, old, meds[i + 1])
    }

    /** An item that was "when needed" and now has a schedule: a dose already logged that day counts as taken. */
    private fun dosesToTick(d: LocalDate, old: Med, new: Med) {
        if (old.slots.isNotEmpty() || new.slots.size != 1) return
        val at = doses(d, old.id).lastOrNull() ?: return
        ticks.getOrPut(d) { mutableMapOf() }.putIfAbsent("${new.id}|${new.slots[0]}", at)
    }

    fun remove(id: Int, today: LocalDate) {
        val i = meds.indexOfFirst { it.id == id }
        if (i < 0) return
        if (meds[i].from == today) meds.removeAt(i) else meds[i] = meds[i].copy(to = today)
    }

    /** Next time each used slot should be checked. */
    fun nextAlarms(now: LocalDateTime): Map<String, LocalDateTime> {
        if (!remind) return emptyMap()
        val used = meds.filter { it.to == null }.flatMap { it.slots }.toSet()
        return SLOTS.filter { it in used }.associateWith { s ->
            now.toLocalDate().atTime(times.getValue(s)).let { if (it > now) it else it.plusDays(1) }
        }
    }

    fun toJson(): String = JSONObject().apply {
        put("v", 2)
        put("remind", remind)
        put("times", JSONObject(times.mapValues { it.value.toString() }))
        put("meds", JSONArray(meds.map { m ->
            JSONObject().put("id", m.id).put("name", m.name).put("dose", m.dose).put("slots", JSONArray(m.slots))
                .put("days", JSONArray(m.days)).put("from", m.from.toString()).put("to", m.to?.toString() ?: "")
                .put("every", m.every).put("start", m.start.toString())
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
                meds += Med(m.getInt("id"), m.getString("name"), m.getString("dose"),
                    List(sl.length()) { sl.getString(it) }, List(dy.length()) { dy.getInt(it) },
                    from, m.getString("to").ifEmpty { null }?.let(LocalDate::parse),
                    // Missing in files written before build 3.
                    m.optInt("every", 1), m.optString("start").ifEmpty { null }?.let(LocalDate::parse) ?: from)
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
            if (o.optInt("v", 1) < 2) for (i in meds.indices) {
                val m = meds[i]
                if (m.slots.isNotEmpty() || (m.every == 1 && m.days.size == 7)) continue
                meds[i] = m.copy(slots = listOf(ANY))
                for (d in extra.keys) dosesToTick(d, m, meds[i])
            }
        }
    }
}
