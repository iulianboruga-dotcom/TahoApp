package ro.upt.tahoapp.domain.model

import java.time.Instant

enum class EventType {
    SHIFT_STARTED,
    SHIFT_ENDED,
    STATUS_CHANGED,
    HISTORY_DECLARED,
    CORRECTION
}

/** De unde provine informatia dintr-un eveniment. */
enum class ActivitySource { GPS, OBD, MANUAL }

/**
 * Un fapt petrecut, consemnat o singura data si niciodata modificat.
 *
 * Acesta este singurul lucru pe care aplicatia il scrie (decizia DA-7).
 * Perioadele de condus si de repaus nu se stocheaza: ele se obtin parcurgand
 * evenimentele in ordine cronologica.
 *
 * Cele doua marcaje de timp au roluri diferite. [occurredAt] spune cand s-a
 * petrecut faptul, [recordedAt] cand a fost scris. In functionare normala
 * difera cu milisecunde; o diferenta mare, sau o ordine care contrazice
 * ordinea de inserare, tradeaza un ceas manipulat (CF37).
 */
data class Event(
    val uuid: String,
    val type: EventType,
    val occurredAt: Instant,
    val recordedAt: Instant,
    val payload: EventPayload,
    val deviceId: String,

    /** Doar pentru evenimentele de tip CORRECTION: ce eveniment inlocuiesc. */
    val correctsUuid: String? = null
)

sealed interface EventPayload {

    data class StatusChanged(
        val status: DriverStatus,
        val source: ActivitySource,
        val manual: Boolean
    ) : EventPayload

    data class ShiftStarted(
        val driverId: String,
        val vehicleId: String?,
        val plateNumber: String?,
        val odometerKm: Int?
    ) : EventPayload

    data class ShiftEnded(
        val odometerKm: Int?,
        /**
         * Adevarat daca tura a fost inchisa de aplicatie dupa o intrerupere a
         * serviciului, nu de sofer. Momentul este ultimul semn de viata al serviciului.
         */
        val automatic: Boolean = false
    ) : EventPayload

    data class HistoryDeclared(
        val currentWeekMinutes: Long,
        val previousWeekMinutes: Long
    ) : EventPayload

    data object Empty : EventPayload
}
