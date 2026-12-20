package ro.upt.tahoapp.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ro.upt.tahoapp.domain.model.ActivitySource
import ro.upt.tahoapp.domain.model.DriverStatus
import ro.upt.tahoapp.domain.model.Event
import ro.upt.tahoapp.domain.model.EventPayload
import ro.upt.tahoapp.domain.model.EventType
import ro.upt.tahoapp.domain.projection.ActivityProjector
import ro.upt.tahoapp.domain.projection.Gap
import ro.upt.tahoapp.domain.projection.Gaps
import ro.upt.tahoapp.domain.rules.ContinuousDrivingAnalyzer
import java.time.Instant
import java.time.ZoneId

/**
 * Intervalele fara date, pe modelul cartelei de tahograf.
 *
 * Scenariul de baza: tura se inchide seara, se redeschide dimineata. Intre ele
 * soferul declara repaus, iar contorul de 4h30 trebuie sa porneasca de la zero.
 */
class GapsTest {

    private var n = 0
    private fun t(s: String) = Instant.parse(s)

    private fun ev(type: EventType, at: String, payload: EventPayload) = Event(
        uuid = "e${n++}", type = type, occurredAt = t(at), recordedAt = t(at),
        payload = payload, deviceId = "test"
    )

    private fun status(at: String, s: DriverStatus, manual: Boolean = false) = ev(
        EventType.STATUS_CHANGED, at,
        EventPayload.StatusChanged(s, if (manual) ActivitySource.MANUAL else ActivitySource.GPS, manual)
    )

    private fun start(at: String) =
        ev(EventType.SHIFT_STARTED, at, EventPayload.ShiftStarted("sofer", null, "B82", 100))

    private fun end(at: String, automatic: Boolean = false) =
        ev(EventType.SHIFT_ENDED, at, EventPayload.ShiftEnded(200, automatic))

    /** Ieri: 4h condus fara pauza, apoi oprire. */
    private fun ieri() = listOf(
        start("2026-12-14T05:00:00Z"),
        status("2026-12-14T05:00:00Z", DriverStatus.REST),
        status("2026-12-14T05:05:00Z", DriverStatus.DRIVING),
        status("2026-12-14T09:05:00Z", DriverStatus.REST),
        end("2026-12-14T09:10:00Z")
    )

    @Test
    fun `dupa oprire, intervalul pana acum este deschis`() {
        val gap = Gaps.openGap(ieri(), t("2026-12-15T05:00:00Z"))
        assertNotNull(gap)
        assertEquals(t("2026-12-14T09:10:00Z"), gap!!.start)
        assertFalse(gap.automatic)
    }

    @Test
    fun `cu tura deschisa nu exista interval deschis`() {
        val evs = ieri() + start("2026-12-15T05:00:00Z")
        assertNull(Gaps.openGap(evs, t("2026-12-15T06:00:00Z")))
    }

    @Test
    fun `o repornire imediata nu cere completare`() {
        assertNull(Gaps.openGap(ieri(), t("2026-12-14T09:10:30Z")))
    }

    @Test
    fun `intervalul necompletat apare ca restant dupa pornire`() {
        val evs = ieri() + start("2026-12-15T05:00:00Z")
        val p = Gaps.pending(evs)
        assertEquals(1, p.size)
        assertEquals(t("2026-12-15T05:00:00Z"), p.single().end)
    }

    @Test
    fun `intervalul completat nu mai apare ca restant`() {
        val evs = ieri() +
            status("2026-12-14T09:10:00Z", DriverStatus.REST, manual = true) +
            start("2026-12-15T05:00:00Z")
        assertTrue(Gaps.pending(evs).isEmpty())
    }

    @Test
    fun `o schimbare manuala obisnuita nu conteaza drept completare`() {
        // Sursa MANUAL, dar nu la inceputul intervalului.
        val evs = ieri() +
            status("2026-12-14T23:00:00Z", DriverStatus.REST, manual = true) +
            start("2026-12-15T05:00:00Z")
        assertEquals(1, Gaps.pending(evs).size)
    }

    @Test
    fun `repausul declarat reseteaza contorul de condus continuu`() {
        val now = t("2026-12-15T06:00:00Z")
        val fara = ieri() + start("2026-12-15T05:00:00Z") +
            status("2026-12-15T05:00:00Z", DriverStatus.REST) +
            status("2026-12-15T05:10:00Z", DriverStatus.DRIVING)
        val cu = fara + status("2026-12-14T09:10:00Z", DriverStatus.REST, manual = true)

        val inainte = ContinuousDrivingAnalyzer.analyze(ActivityProjector.project(fara, now), now)
        val dupa = ContinuousDrivingAnalyzer.analyze(ActivityProjector.project(cu, now), now)

        // Fara completare, condusul de ieri (4h) se aduna cu cel de azi (50 min).
        assertEquals(290L, inainte.accumulated.toMinutes())
        assertEquals(50L, dupa.accumulated.toMinutes())
    }

    @Test
    fun `repausul declarat la momentul opririi nu este anulat de oprire`() {
        // Baza de date poate intoarce cele doua evenimente in orice ordine.
        val now = t("2026-12-15T06:00:00Z")
        val evs = listOf(status("2026-12-14T09:10:00Z", DriverStatus.REST, manual = true)) + ieri() +
            start("2026-12-15T05:00:00Z") + status("2026-12-15T05:00:00Z", DriverStatus.REST)
        val repaus = ActivityProjector.project(evs, now)
            .single { it.start == t("2026-12-14T09:10:00Z") }
        assertEquals(t("2026-12-15T05:00:00Z"), repaus.end)
    }

    @Test
    fun `tura noua porneste din repaus, nu din starea de ieri`() {
        val evs = listOf(
            start("2026-12-14T05:00:00Z"),
            status("2026-12-14T05:05:00Z", DriverStatus.DRIVING),
            end("2026-12-14T09:10:00Z"),
            start("2026-12-15T05:00:00Z")
        )
        assertTrue(Gaps.isFreshShift(evs))
        assertFalse(Gaps.isFreshShift(evs + status("2026-12-15T05:01:00Z", DriverStatus.REST)))
    }

    @Test
    fun `completarea unui interval vechi nu face tura curenta sa para noua`() {
        val evs = ieri() + start("2026-12-15T05:00:00Z") +
            status("2026-12-15T05:00:00Z", DriverStatus.REST) +
            status("2026-12-14T09:10:00Z", DriverStatus.REST, manual = true)
        assertFalse(Gaps.isFreshShift(evs))
    }

    @Test
    fun `inchiderea automata este recunoscuta`() {
        val evs = listOf(start("2026-12-14T05:00:00Z"), end("2026-12-14T11:52:00Z", automatic = true),
            start("2026-12-14T15:47:00Z"))
        assertTrue(Gaps.pending(evs).single().automatic)
    }

    @Test
    fun `ora de sfarsit trece peste miezul noptii`() {
        val zone = ZoneId.of("Atlantic/Canary")
        // 14.12, 21:00 local -> „05:30” inseamna 15.12, 05:30 local (iarna, UTC+0).
        val r = Gaps.resolveEnd(t("2026-12-14T21:00:00Z"), 5, 30, zone)
        assertEquals(t("2026-12-15T05:30:00Z"), r)
        // „22:00” dupa 21:00 inseamna in aceeasi seara.
        assertEquals(t("2026-12-14T22:00:00Z"), Gaps.resolveEnd(t("2026-12-14T21:00:00Z"), 22, 0, zone))
    }

    @Test
    fun `segmentele acopera exact intervalul`() {
        val gap = Gap(t("2026-12-14T09:10:00Z"), t("2026-12-15T05:00:00Z"), false)
        val s = Gaps.segments(gap, listOf(
            DriverStatus.REST to t("2026-12-15T04:30:00Z"),
            DriverStatus.WORK to null
        ))
        assertNotNull(s)
        assertEquals(2, s!!.size)
        assertEquals(gap.start, s[0].start)
        assertEquals(s[0].end, s[1].start)
        assertEquals(gap.end, s[1].end)
    }

    @Test
    fun `segmentele gresite se resping`() {
        val gap = Gap(t("2026-12-14T09:10:00Z"), t("2026-12-15T05:00:00Z"), false)
        // In afara intervalului.
        assertNull(Gaps.segments(gap, listOf(DriverStatus.REST to t("2026-12-15T06:00:00Z"), DriverStatus.WORK to null)))
        // In ordine inversa.
        assertNull(Gaps.segments(gap, listOf(
            DriverStatus.REST to t("2026-12-15T04:00:00Z"),
            DriverStatus.WORK to t("2026-12-15T03:00:00Z"),
            DriverStatus.REST to null
        )))
        // Condusul nu se declara.
        assertNull(Gaps.segments(gap, listOf(DriverStatus.DRIVING to null)))
    }
}
