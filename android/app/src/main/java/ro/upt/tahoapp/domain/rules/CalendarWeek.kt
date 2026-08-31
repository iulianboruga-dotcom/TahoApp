package ro.upt.tahoapp.domain.rules

import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneOffset
import java.time.temporal.TemporalAdjusters

/**
 * Saptamana calendaristica, asa cum o defineste art. 4 lit. (i) din
 * Regulamentul 561/2006: intervalul de luni ora 00:00 pana duminica ora 24:00.
 *
 * Doua precizari care sunt sursa celor mai frecvente erori de implementare:
 *
 * 1. NU este o fereastra glisanta de sapte zile. Contorul saptamanal se
 *    reseteaza lunea, indiferent cat a condus soferul in zilele precedente.
 *
 * 2. Granita se masoara in UTC, ca la tahograful real. In Romania, resetarea
 *    are loc luni la ora 3 dimineata vara si 2 iarna, nu la miezul noptii.
 *
 * Intervalul este semideschis: [start, end).
 */
data class CalendarWeek(val start: Instant, val end: Instant) {

    operator fun contains(moment: Instant): Boolean =
        !moment.isBefore(start) && moment.isBefore(end)

    /** Saptamana imediat anterioara. */
    fun previous(): CalendarWeek = containing(start.minusSeconds(1))

    /** Saptamana imediat urmatoare. */
    fun next(): CalendarWeek = containing(end)

    /** Intervalul acoperind aceasta saptamana si pe cea precedenta, pentru limita bisaptamanala. */
    fun withPrevious(): CalendarWeek = CalendarWeek(previous().start, end)

    companion object {

        /** Saptamana calendaristica in care cade momentul dat. */
        fun containing(moment: Instant): CalendarWeek {
            val monday = moment.atZone(ZoneOffset.UTC)
                .toLocalDate()
                .with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

            val start = monday.atStartOfDay(ZoneOffset.UTC).toInstant()
            val end = monday.plusWeeks(1).atStartOfDay(ZoneOffset.UTC).toInstant()

            return CalendarWeek(start, end)
        }
    }
}
