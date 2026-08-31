package ro.upt.tahoapp.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ro.upt.tahoapp.domain.rules.CalendarWeek
import java.time.Duration
import java.time.Instant

class CalendarWeekTest {

    /** Miercuri, 8 iulie 2026, ora 14:33 UTC. */
    private val miercuri = Instant.parse("2026-07-08T14:33:00Z")

    @Test
    fun `saptamana incepe luni la miezul noptii UTC`() {
        val week = CalendarWeek.containing(miercuri)

        assertEquals(Instant.parse("2026-07-06T00:00:00Z"), week.start)
        assertEquals(Instant.parse("2026-07-13T00:00:00Z"), week.end)
    }

    @Test
    fun `duminica seara apartine saptamanii care se incheie`() {
        val duminicaSeara = Instant.parse("2026-07-12T23:59:59Z")

        assertEquals(
            CalendarWeek.containing(miercuri),
            CalendarWeek.containing(duminicaSeara)
        )
    }

    @Test
    fun `luni la miezul noptii incepe saptamana urmatoare`() {
        val week = CalendarWeek.containing(miercuri)
        val luniUrmatoare = Instant.parse("2026-07-13T00:00:00Z")

        assertFalse(luniUrmatoare in week)
        assertEquals(week.next(), CalendarWeek.containing(luniUrmatoare))
    }

    @Test
    fun `intervalul este semideschis`() {
        val week = CalendarWeek.containing(miercuri)

        assertTrue(week.start in week)
        assertFalse(week.end in week)
    }

    @Test
    fun `nu este o fereastra glisanta de sapte zile`() {
        // Duminica si lunea imediat urmatoare sunt la mai putin de 24 de ore
        // distanta, dar in saptamani diferite.
        val duminica = Instant.parse("2026-07-12T20:00:00Z")
        val luni = Instant.parse("2026-07-13T06:00:00Z")

        assertTrue(Duration.between(duminica, luni) < Duration.ofDays(1))
        assertFalse(CalendarWeek.containing(duminica) == CalendarWeek.containing(luni))
    }

    @Test
    fun `saptamana precedenta se leaga exact de cea curenta`() {
        val week = CalendarWeek.containing(miercuri)
        val previous = week.previous()

        assertEquals(week.start, previous.end)
        assertEquals(Duration.ofDays(7), Duration.between(previous.start, previous.end))
    }

    @Test
    fun `intervalul bisaptamanal acopera exact paisprezece zile`() {
        val range = CalendarWeek.containing(miercuri).withPrevious()

        assertEquals(Duration.ofDays(14), Duration.between(range.start, range.end))
    }

    @Test
    fun `granita cade in Romania la ora trei dimineata vara`() {
        // Consecinta practica a masurarii in UTC, semnalata in decizia DA-6.
        val start = CalendarWeek.containing(miercuri).start
        val oraRomaniei = start.atZone(java.time.ZoneId.of("Europe/Bucharest"))

        assertEquals(3, oraRomaniei.hour)
    }
}
