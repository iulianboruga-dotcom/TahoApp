package ro.upt.tahoapp.data.local

import ro.upt.tahoapp.domain.model.ActivitySource
import ro.upt.tahoapp.domain.model.DriverStatus
import ro.upt.tahoapp.domain.model.Event
import ro.upt.tahoapp.domain.model.EventPayload
import ro.upt.tahoapp.domain.model.EventType
import java.time.Instant
import java.util.UUID

/**
 * Construieste evenimentele care urmeaza sa fie adaugate in jurnal.
 *
 * Aici se atribuie identificatorul unic si cele doua marcaje de timp.
 * Distinctia dintre ele este esentiala: [occurredAt] este momentul in care
 * s-a petrecut faptul — pentru o tranzitie confirmata, momentul in care a
 * inceput conditia, nu cel in care s-a confirmat — iar `recordedAt` este
 * momentul scrierii.
 */
class EventFactory(private val deviceId: String) {

    fun statusChanged(
        status: DriverStatus,
        occurredAt: Instant,
        source: ActivitySource = ActivitySource.GPS,
        manual: Boolean = false
    ): Event = build(
        type = EventType.STATUS_CHANGED,
        occurredAt = occurredAt,
        payload = EventPayload.StatusChanged(status, source, manual)
    )

    fun shiftStarted(
        driverId: String,
        vehicleId: String?,
        plateNumber: String?,
        odometerKm: Int?,
        occurredAt: Instant = Instant.now()
    ): Event = build(
        type = EventType.SHIFT_STARTED,
        occurredAt = occurredAt,
        payload = EventPayload.ShiftStarted(driverId, vehicleId, plateNumber, odometerKm)
    )

    fun shiftEnded(
        odometerKm: Int?,
        occurredAt: Instant = Instant.now(),
        automatic: Boolean = false
    ): Event = build(
        type = EventType.SHIFT_ENDED,
        occurredAt = occurredAt,
        payload = EventPayload.ShiftEnded(odometerKm, automatic)
    )

    fun historyDeclared(
        currentWeekMinutes: Long,
        previousWeekMinutes: Long,
        occurredAt: Instant = Instant.now()
    ): Event = build(
        type = EventType.HISTORY_DECLARED,
        occurredAt = occurredAt,
        payload = EventPayload.HistoryDeclared(currentWeekMinutes, previousWeekMinutes)
    )

    private fun build(type: EventType, occurredAt: Instant, payload: EventPayload) = Event(
        uuid = UUID.randomUUID().toString(),
        type = type,
        occurredAt = occurredAt,
        recordedAt = Instant.now(),
        payload = payload,
        deviceId = deviceId
    )
}
