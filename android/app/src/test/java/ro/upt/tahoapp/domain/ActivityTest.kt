package ro.upt.tahoapp.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import ro.upt.tahoapp.domain.model.Activity
import ro.upt.tahoapp.domain.model.DriverStatus
import ro.upt.tahoapp.domain.model.drivingWithin
import ro.upt.tahoapp.domain.rules.CalendarWeek
import java.time.Duration
import java.time.Instant

class ActivityTest {

    private fun activity(
        status: DriverStatus,
        from: String,
        to: String?
    ) = Activity("test-$from", status, Instant.parse(from), to?.let { Instant.parse(it) })

    @Test
    fun `perioada in curs se masoara pana la momentul evaluarii`() {
        val a = activity(DriverStatus.DRIVING, "2026-07-08T10:00:00Z", null)
        val now = Instant.parse("2026-07-08T10:45:00Z")

        assertTrue(a.isOpen)
        assertEquals(Duration.ofMinutes(45), a.duration(now))
    }

    @Test
    fun `perioada care traverseaza granita saptamanii se imparte corect`() {
        // Repaus de duminica 22:00 pana luni 08:00 UTC.
        val repaus = activity(DriverStatus.REST, "2026-07-12T22:00:00Z", "2026-07-13T08:00:00Z")
        val now = Instant.parse("2026-07-13T09:00:00Z")

        val saptamanaVeche = CalendarWeek.containing(Instant.parse("2026-07-08T00:00:00Z"))
        val saptamanaNoua = saptamanaVeche.next()

        val inVeche = repaus.durationWithin(saptamanaVeche.start, saptamanaVeche.end, now)
        val inNoua = repaus.durationWithin(saptamanaNoua.start, saptamanaNoua.end, now)

        assertEquals(Duration.ofHours(2), inVeche)
        assertEquals(Duration.ofHours(8), inNoua)
        assertEquals(repaus.duration(now), inVeche + inNoua)
    }

    @Test
    fun `perioada complet in afara intervalului nu contribuie`() {
        val a = activity(DriverStatus.DRIVING, "2026-07-01T10:00:00Z", "2026-07-01T11:00:00Z")
        val now = Instant.parse("2026-07-08T00:00:00Z")
        val week = CalendarWeek.containing(now)

        assertEquals(Duration.ZERO, a.durationWithin(week.start, week.end, now))
    }

    @Test
    fun `numai conducerea se aduna in totalul saptamanal`() {
        val now = Instant.parse("2026-07-08T20:00:00Z")
        val week = CalendarWeek.containing(now)

        val activitati = listOf(
            activity(DriverStatus.DRIVING, "2026-07-08T08:00:00Z", "2026-07-08T12:00:00Z"),
            activity(DriverStatus.WORK, "2026-07-08T12:00:00Z", "2026-07-08T13:00:00Z"),
            activity(DriverStatus.REST, "2026-07-08T13:00:00Z", "2026-07-08T14:00:00Z"),
            activity(DriverStatus.DRIVING, "2026-07-08T14:00:00Z", "2026-07-08T16:30:00Z")
        )

        assertEquals(
            Duration.ofHours(6).plusMinutes(30),
            activitati.drivingWithin(week.start, week.end, now)
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun `o perioada nu se poate incheia inaintea inceputului`() {
        activity(DriverStatus.DRIVING, "2026-07-08T10:00:00Z", "2026-07-08T09:00:00Z")
    }
}
