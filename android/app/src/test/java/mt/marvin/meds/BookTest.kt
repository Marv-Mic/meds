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
        save(Med(0, "A", "2 puffs", listOf("Morning", "Evening"), all, d0), d0)
        save(Med(0, "B", "", listOf("Morning"), listOf(1, 3), d0), d0)
    }

    @Test fun ticksAndScores() {
        val b = book()
        assertEquals(0 to 3, b.score(d0))
        assertEquals(0 to 2, b.score(d0.plusDays(1)))
        assertEquals(0 to 0, b.score(d0.minusDays(1)))
        b.pending(d0, "Morning").forEach { b.tick(d0, it, true, at(d0, 8)) }
        assertEquals(2 to 3, b.score(d0))
        assertEquals("08:05", b.tickedAt(d0, b.due(d0)[0]))
        assertTrue(b.pending(d0, "Morning").isEmpty())
        val late = b.pending(d0, "Evening").single()
        b.tick(d0, late, true, at(d0.plusDays(1), 9))
        assertEquals("", b.tickedAt(d0, late))
        b.tick(d0, late, false, at(d0, 9))
        assertNull(b.tickedAt(d0, late))
    }

    @Test fun changingTheScheduleKeepsHistoryAndTodaysTicks() {
        val b = book()
        val d1 = d0.plusDays(1)
        b.due(d1).forEach { b.tick(d1, it, true, at(d1, 8)) }
        b.save(b.meds[0].copy(slots = listOf("Evening")), d1)
        assertEquals(0 to 3, b.score(d0))
        assertEquals(1 to 1, b.score(d1))
        b.save(b.meds[1].copy(name = "New"), d1.plusDays(3))
        assertEquals("New", b.due(d1).single().med.name)
        b.remove(b.meds[1].id, d1.plusDays(3))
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
        b.save(Med(0, "C \"x\"", "", emptyList(), all, d0), d0)
        b.addDose(d0, 3, at(d0, 14)); b.addDose(d0, 3, at(d0, 15)); b.removeDose(d0, 3)
        b.tick(d0, b.due(d0)[0], true, at(d0, 8))
        b.remove(1, d0.plusDays(2))
        val c = Book.fromJson(b.toJson())
        assertEquals(b.meds, c.meds)
        assertEquals(b.times, c.times)
        assertEquals(listOf("14:05"), c.doses(d0, 3))
        assertEquals(1 to 3, c.score(d0))
        assertEquals(1, c.asNeeded(d0).size)
    }

    @Test fun everyOtherDayAlternatesAcrossMonthsYearsAndClockChanges() {
        val s = LocalDate.of(2026, 12, 29)
        val b = Book()
        b.save(Med(0, "Z", "", listOf("Morning"), all, s, every = 2, start = s.plusDays(1)), s)
        for (n in 0..800L) assertEquals("day $n", if (n % 2 == 1L) 1 else 0, b.due(s.plusDays(n)).size)
        // Renaming on an off day keeps the rhythm and the same item; moving it by a day starts a new one.
        val off = s.plusDays(10)
        b.save(b.meds[0].copy(name = "Y", start = off.plusDays(1)), off)
        assertEquals(1, b.meds.size)
        assertEquals(1, b.due(off.plusDays(1)).size)
        b.save(b.meds[0].copy(start = off), off)
        assertEquals(listOf(1, 1, 0, 1), listOf(-1L, 0L, 1L, 2L).map { b.due(off.plusDays(it)).size })
        val c = Book.fromJson(b.toJson())
        assertEquals(b.meds, c.meds)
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
        assertEquals(b.meds, c.meds)
        // Switching one over by hand keeps today's dose as a tick.
        c.addDose(d0, 2, at(d0, 13))
        c.save(c.meds[1].copy(slots = listOf(ANY)), d0)
        assertEquals(2 to 2, c.score(d0))
    }
}
