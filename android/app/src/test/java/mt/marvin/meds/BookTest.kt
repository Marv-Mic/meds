package mt.marvin.meds

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

class BookTest {
    private val d0 = LocalDate.of(2026, 3, 2) // a Monday
    private val all = (1..7).toList()
    private fun at(d: LocalDate, h: Int) = d.atTime(h, 5)
    private fun book() = Book().apply {
        save(Item(0, "A", "2 puffs", listOf("Morning", "Evening"), all, d0), d0)
        save(Item(0, "B", "", listOf("Morning"), listOf(1, 3), d0), d0)
    }

    @Test fun ticksAndScores() {
        val b = book()
        assertEquals(0 to 3, b.score(d0))
        assertEquals(0 to 2, b.score(d0.plusDays(1)))
        assertEquals(0 to 0, b.score(d0.minusDays(1)))
        b.left(d0, "Morning").forEach { b.tick(it, true, at(d0, 8)) }
        assertEquals(2 to 3, b.score(d0))
        assertEquals("08:05", b.tickedAt(b.due(d0)[0]))
        assertTrue(b.left(d0, "Morning").isEmpty())
        val late = b.left(d0, "Evening").single()
        b.tick(late, true, at(d0.plusDays(1), 9))
        assertEquals("2026-03-03 09:05", b.tickedAt(late))
        b.tick(late, false, at(d0, 9))
        assertNull(b.tickedAt(late))
    }

    @Test fun changingTheScheduleKeepsHistoryAndTodaysTicks() {
        val b = book()
        val d1 = d0.plusDays(1)
        b.due(d1).forEach { b.tick(it, true, at(d1, 8)) }
        b.save(b.items[0].copy(slots = listOf("Evening")), d1)
        assertEquals(0 to 3, b.score(d0))
        assertEquals(1 to 1, b.score(d1))
        b.save(b.items[1].copy(name = "New"), d1.plusDays(3))
        assertEquals("New", b.due(d1).single().item.name)
        b.remove(b.items[1].id, d1.plusDays(3))
        assertEquals(1 to 1, b.score(d1))
        assertEquals(0 to 0, b.score(d1.plusDays(3)))
    }

    @Test fun alarmsFollowSlotsAndSwitch() {
        val b = book()
        val n = b.nextAlarms(at(d0, 12))
        assertEquals(setOf("Morning", "Evening"), n.keys)
        assertEquals(LocalDateTime.of(2026, 3, 3, 8, 0), n["Morning"])
        assertEquals(LocalDateTime.of(2026, 3, 2, 20, 0), n["Evening"])
        b.remind = false
        assertTrue(b.nextAlarms(at(d0, 12)).isEmpty())
    }

    @Test fun savesAndLoads() {
        val b = book()
        b.times["Morning"] = LocalTime.of(7, 30)
        b.save(Item(0, "C \"x\"", "", emptyList(), all, d0), d0)
        b.addCount(d0, 3, at(d0, 14)); b.addCount(d0, 3, at(d0, 15)); b.removeCount(d0, 3)
        b.tick(b.due(d0)[0], true, at(d0, 8))
        b.remove(1, d0.plusDays(2))
        val c = Book.fromJson(b.toJson())
        assertEquals(b.items, c.items)
        assertEquals(b.times, c.times)
        assertEquals(listOf("14:05"), c.counts(d0, 3))
        assertEquals(1 to 3, c.score(d0))
        assertEquals(1, c.asNeeded(d0).size)
    }

    @Test fun everyOtherDayAlternatesAcrossMonthsYearsAndClockChanges() {
        val s = LocalDate.of(2026, 12, 29)
        val b = Book()
        b.save(Item(0, "Z", "", listOf("Morning"), all, s, every = 2, start = s.plusDays(1)), s)
        for (n in 0..800L) assertEquals("day $n", if (n % 2 == 1L) 1 else 0, b.due(s.plusDays(n)).size)
        // Renaming on an off day keeps the rhythm and the same item; moving it by a day starts a new one.
        val off = s.plusDays(10)
        b.save(b.items[0].copy(name = "Y", start = off.plusDays(1)), off)
        assertEquals(1, b.items.size)
        assertEquals(1, b.due(off.plusDays(1)).size)
        b.save(b.items[0].copy(start = off), off)
        assertEquals(listOf(1, 1, 0, 1), listOf(-1L, 0L, 1L, 2L).map { b.due(off.plusDays(it)).size })
        val c = Book.fromJson(b.toJson())
        assertEquals(b.items, c.items)
    }

    @Test fun loadsFilesFromBuild2() {
        val old = """{"v":1,"remind":true,"times":{"Morning":"07:30","Afternoon":"14:00","Evening":"20:00"},
            "meds":[{"id":1,"name":"A","dose":"2 puffs","slots":["Morning","Evening"],"days":[1,2,3,4,5,6,7],"from":"2026-03-02","to":""}],
            "ticks":{"2026-03-02":{"1|Morning":"08:05"}},"extra":{}}"""
        val b = Book.fromJson(old)
        assertEquals(1 to 2, b.score(d0))
        assertEquals(0 to 2, b.score(d0.plusDays(1)))
        assertEquals(LocalTime.of(7, 30), b.times["Morning"])
    }

    @Test fun oldItemsWithSetDaysButNoTimeBecomeAnyTime() {
        fun med(id: Int, days: String, every: Int) = """{"id":$id,"name":"M$id","dose":"","slots":[],"days":$days,"from":"2026-03-02","to":"","every":$every,"start":"2026-03-02"}"""
        val b = Book.fromJson("""{"v":1,"remind":true,"times":{"Evening":"21:00"},"ticks":{},"extra":{"2026-03-02":{"1":["12:30"]}},
            "meds":[${med(1, "[1,2,3,4,5,6,7]", 2)},${med(2, "[1,2,3,4,5,6,7]", 1)}]}""")
        assertEquals(1 to 1, b.score(d0))
        assertEquals(0 to 0, b.score(d0.plusDays(1)))
        assertEquals(0 to 1, b.score(d0.plusDays(2)))
        assertEquals(listOf(2), b.asNeeded(d0).map { it.id })
        assertEquals(LocalTime.of(20, 0), b.nextAlarms(at(d0, 12)).getValue(ANY).toLocalTime())
        // A real "when needed" item stays that way after saving.
        val c = Book.fromJson(b.toJson())
        assertEquals(b.items, c.items)
        // Switching one over by hand keeps today's dose as a tick.
        c.addCount(d0, 2, at(d0, 13))
        c.save(c.items[1].copy(slots = listOf(ANY)), d0)
        assertEquals(2 to 2, c.score(d0))
    }

    private fun date(y: Int, m: Int, d: Int) = LocalDate.of(y, m, d)
    private fun dated(k: Kind, from: LocalDate, date: LocalDate? = null, dom: Int = 1, lead: Int = 0, span: Span = Span.MONTHS, both: Boolean = false, what: String = "") =
        Item(0, "X", "", listOf("Morning"), all, from, kind = k, date = date, dom = dom, lead = lead, span = span, both = both, what = what)
    private fun Book.dueDays(a: LocalDate, n: Int) = (0 until n).map { a.plusDays(it.toLong()) }.filter { due(it).isNotEmpty() }

    @Test fun monthly() {
        val b = Book(); val s = date(2026, 12, 31)
        b.save(dated(Kind.MONTH, s, dom = 1), s)
        assertEquals(listOf(date(2027, 1, 1), date(2027, 2, 1), date(2027, 3, 1)), b.dueDays(s, 75))
        val e = Book(); e.save(dated(Kind.MONTH, s, dom = 31), s)
        assertEquals(listOf(s, date(2027, 1, 31), date(2027, 2, 28), date(2027, 3, 31), date(2027, 4, 30)), e.dueDays(s, 122))
        val w = Book(); w.save(dated(Kind.MONTH, s, dom = 1, lead = 3, span = Span.DAYS), s)
        assertEquals(listOf(s, date(2027, 1, 29), date(2027, 2, 26)), w.dueDays(s, 75))
    }

    @Test fun yearlySomeMonthsBefore() {
        val b = Book(); val s = date(2026, 12, 31)
        b.save(dated(Kind.YEAR, s, date(2027, 4, 30), lead = 2, what = "Licence expires"), s)
        assertEquals(listOf(date(2027, 2, 28), date(2028, 2, 29), date(2029, 2, 28)), b.dueDays(s, 3 * 365))
        val x = b.due(date(2027, 2, 28)).single()
        assertEquals("Licence expires: Fri 30 Apr, in 2 months", Words.about(x.item, x.event, x.day))
        // Too late for the early notice: it comes straight away, then moves to next year.
        val c = Book(); c.save(dated(Kind.YEAR, s, date(2027, 1, 10), lead = 1), s)
        assertEquals(listOf(s, date(2027, 12, 10)), c.dueDays(s, 365))
        // A date picked in an earlier year still counts from now on.
        val o = Book(); o.save(dated(Kind.YEAR, s, date(2020, 2, 29)), s)
        assertEquals(listOf(date(2027, 2, 28), date(2028, 2, 29)), o.dueDays(s, 500))
    }

    @Test fun birthdays() {
        val b = Book(); val s = date(2026, 12, 31)
        b.save(dated(Kind.BIRTHDAY, s, date(1990, 3, 31), lead = 1, both = true).copy(name = "Alex"), s)
        assertEquals(listOf(date(2027, 2, 28), date(2027, 3, 31), date(2028, 2, 29), date(2028, 3, 31)), b.dueDays(s, 600))
        val i = b.items[0]
        assertEquals("Alex's birthday", i.title)
        assertEquals("Wed 31 Mar, in 31 days, turns 37", Words.about(i, date(2027, 3, 31), date(2027, 2, 28)))
        assertEquals("Today, turns 37", Words.about(i, date(2027, 3, 31), date(2027, 3, 31)))
        // Unticked early notice stays until the day itself takes over.
        assertEquals(1, b.late(date(2027, 3, 15)).size)
        assertEquals(1, b.left(date(2027, 3, 31)).size)
        assertEquals(date(2027, 3, 31), b.left(date(2027, 4, 2)).single().day)
    }

    @Test fun missedMonthlyStaysUntilTicked() {
        val b = Book(); val s = date(2026, 12, 31); val now = date(2027, 1, 4)
        b.save(dated(Kind.MONTH, s, dom = 1), s)
        assertEquals(0, b.left(s).size)
        val x = b.left(now, "Morning").single()
        assertEquals(date(2027, 1, 1), x.day)
        b.tick(x, true, at(now, 9))
        assertEquals(0, b.left(now).size)
        assertEquals(1, b.late(now).size)
        assertEquals(0, b.late(now.plusDays(1)).size)
        assertEquals(1 to 1, b.score(date(2027, 1, 1)))
    }

    @Test fun onceIsFinishedWhenTicked() {
        val b = Book(); val s = date(2026, 12, 31)
        b.save(dated(Kind.ONCE, s, date(2027, 1, 6)).copy(slots = listOf(EXACT), at = LocalTime.of(17, 30)), s)
        assertEquals(listOf(date(2027, 1, 6)), b.dueDays(s, 800))
        assertEquals(date(2027, 1, 6).atTime(17, 30), b.nextExact(at(date(2027, 1, 6), 9)).values.single())
        assertTrue(b.nextAlarms(at(s, 9)).isEmpty())
        assertFalse(b.finished(b.items[0], date(2027, 1, 7)))
        b.left(date(2027, 1, 7)).forEach { b.tick(it, true, at(date(2027, 1, 7), 9)) }
        assertTrue(b.finished(b.items[0], date(2027, 1, 7)))
        assertTrue(b.nextExact(at(date(2027, 1, 7), 9)).isEmpty())
        assertEquals(b.items, Book.fromJson(b.toJson()).items)
    }

    @Test fun loadsFilesFromMeds() {
        val b = Book.fromJson("""{"v":2,"remind":true,"times":{"Morning":"07:30"},"extra":{},"ticks":{"2026-12-28":{"1|Morning":"08:05"}},
            "meds":[{"id":1,"name":"A","dose":"n","slots":["Morning"],"days":[1,2,3,4,5,6,7],"from":"2026-12-28","to":"","every":2,"start":"2026-12-28"}]}""")
        assertEquals(1 to 1, b.score(date(2026, 12, 28)))
        assertEquals(0, b.due(date(2026, 12, 29)).size)
        assertEquals("n", b.items[0].note)
    }
}
