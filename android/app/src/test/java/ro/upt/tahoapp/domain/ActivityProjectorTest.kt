package ro.upt.tahoapp.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ro.upt.tahoapp.domain.model.ActivitySource
import ro.upt.tahoapp.domain.model.DriverStatus
import ro.upt.tahoapp.domain.model.Event
import ro.upt.tahoapp.domain.model.EventPayload
import ro.upt.tahoapp.domain.model.EventType
import ro.upt.tahoapp.domain.projection.ActivityProjector
import java.time.Duration
import java.time.Instant

class ActivityProjectorTest {

    private val start = Instant.parse("2026-07-06T06:00:00Z")
    private var counter = 0

    private fun statusEvent(
        status: DriverStatus,
        atMinutes: Long,
        manual: Boolean = false
    ): Event {
        val moment = start.plus(Duration.ofMinutes(atMinutes))
        return Event(
            uuid = "e${counter++}",
            type = EventType.STATUS_CHANGED,
            occurredAt = moment,
            recordedAt = moment,
            payload = EventPayload.StatusChanged(
                status = status,
                source = if (manual) ActivitySource.MANUAL else ActivitySource.GPS,
                manual = manual
            ),
            deviceId = "test"
        )
    }

    private fun now(minutes: Long) = start.plus(Duration.ofMinutes(minutes))

    @Test
    fun `jurnalul gol nu produce nicio perioada`() {
        assertTrue(ActivityProjector.project(emptyList(), now(0)).isEmpty())
    }

    @Test
    fun `un singur eveniment deschide o perioada in curs`() {
        val activities = ActivityProjector.project(
            listOf(statusEvent(DriverStatus.DRIVING, 0)),
            now(30)
        )

        assertEquals(1, activities.size)
        assertEquals(DriverStatus.DRIVING, activities[0].status)
        assertNull(activities[0].end)
        assertEquals(Duration.ofMinutes(30), activities[0].duration(now(30)))
    }

    @Test
    fun `fiecare eveniment inchide perioada precedenta`() {
        val events = listOf(
            statusEvent(DriverStatus.REST, 0),
            statusEvent(DriverStatus.DRIVING, 20),
            statusEvent(DriverStatus.WORK, 80),
            statusEvent(DriverStatus.REST, 110)
        )

        val activities = ActivityProjector.project(events, now(150))

        assertEquals(4, activities.size)
        assertEquals(Duration.ofMinutes(20), activities[0].duration(now(150)))
        assertEquals(Duration.ofMinutes(60), activities[1].duration(now(150)))
        assertEquals(Duration.ofMinutes(30), activities[2].duration(now(150)))
        assertEquals(Duration.ofMinutes(40), activities[3].duration(now(150)))
        assertNull(activities[3].end)
    }

    @Test
    fun `perioadele sunt continue, fara goluri`() {
        val events = listOf(
            statusEvent(DriverStatus.REST, 0),
            statusEvent(DriverStatus.DRIVING, 45),
            statusEvent(DriverStatus.REST, 200)
        )

        val activities = ActivityProjector.project(events, now(240))

        for (i in 0 until activities.size - 1) {
            assertEquals(activities[i].end, activities[i + 1].start)
        }
    }

    @Test
    fun `evenimentele sosite in dezordine se ordoneaza dupa momentul producerii`() {
        val events = listOf(
            statusEvent(DriverStatus.REST, 100),
            statusEvent(DriverStatus.DRIVING, 20),
            statusEvent(DriverStatus.REST, 0)
        )

        val activities = ActivityProjector.project(events, now(150))

        assertEquals(DriverStatus.REST, activities[0].status)
        assertEquals(DriverStatus.DRIVING, activities[1].status)
        assertEquals(Duration.ofMinutes(80), activities[1].duration(now(150)))
    }

    @Test
    fun `doua evenimente in aceeasi milisecunda nu produc o perioada de durata zero`() {
        val events = listOf(
            statusEvent(DriverStatus.DRIVING, 0),
            statusEvent(DriverStatus.REST, 0)
        )

        val activities = ActivityProjector.project(events, now(60))

        assertEquals(1, activities.size)
        assertEquals(DriverStatus.REST, activities[0].status)
    }

    @Test
    fun `sfarsitul turei inchide perioada deschisa`() {
        val events = listOf(
            statusEvent(DriverStatus.DRIVING, 0),
            Event(
                uuid = "shift-end",
                type = EventType.SHIFT_ENDED,
                occurredAt = now(90),
                recordedAt = now(90),
                payload = EventPayload.ShiftEnded(odometerKm = 240_180),
                deviceId = "test"
            )
        )

        val activities = ActivityProjector.project(events, now(300))

        assertEquals(now(90), activities[0].end)
        assertEquals(Duration.ofMinutes(90), activities[0].duration(now(300)))
    }

    @Test
    fun `o corectie inlocuieste starea, fara sa stearga originalul`() {
        val original = statusEvent(DriverStatus.REST, 60)
        val events = listOf(
            statusEvent(DriverStatus.DRIVING, 0),
            original,
            Event(
                uuid = "corr",
                type = EventType.CORRECTION,
                occurredAt = original.occurredAt,
                recordedAt = now(500),
                payload = EventPayload.StatusChanged(
                    status = DriverStatus.WORK,
                    source = ActivitySource.MANUAL,
                    manual = true
                ),
                deviceId = "web",
                correctsUuid = original.uuid
            )
        )

        val activities = ActivityProjector.project(events, now(120))

        assertEquals(2, activities.size)
        // sistemul detectase repaus; dispecerul a corectat in "alta munca"
        assertEquals(DriverStatus.WORK, activities[1].status)
        // evenimentul original ramane in jurnal
        assertTrue(events.any { it.uuid == original.uuid })
    }

    @Test
    fun `evenimentele care nu privesc starea nu produc perioade`() {
        val events = listOf(
            Event(
                uuid = "shift",
                type = EventType.SHIFT_STARTED,
                occurredAt = start,
                recordedAt = start,
                payload = EventPayload.ShiftStarted("sofer-1", "veh-1", "TM 01 ABC", 240_000),
                deviceId = "test"
            ),
            statusEvent(DriverStatus.REST, 0)
        )

        val activities = ActivityProjector.project(events, now(60))

        assertEquals(1, activities.size)
        assertEquals(DriverStatus.REST, activities[0].status)
    }
}
