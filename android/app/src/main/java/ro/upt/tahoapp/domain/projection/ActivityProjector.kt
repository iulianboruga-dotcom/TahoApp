package ro.upt.tahoapp.domain.projection

import ro.upt.tahoapp.domain.model.Activity
import ro.upt.tahoapp.domain.model.Event
import ro.upt.tahoapp.domain.model.EventPayload
import ro.upt.tahoapp.domain.model.EventType
import java.time.Instant

/**
 * Transforma jurnalul de evenimente in perioade de activitate.
 *
 * Aceasta este operatia care inlocuieste stocarea perioadelor. Un tahograf
 * inregistreaza *momentul in care soferul a trecut din condus in repaus*, nu
 * *durata perioadei de condus* — durata se deduce. La fel si aici: fiecare
 * eveniment de schimbare a starii incheie perioada precedenta si o deschide
 * pe urmatoarea.
 *
 * Rezultatul este un cache: se poate arunca si reconstrui oricand, fara
 * pierdere de informatie. De aceea are voie sa fie modificat, spre deosebire
 * de jurnalul din care provine.
 *
 * Functia este pura si nu depinde de Android.
 */
object ActivityProjector {

    fun project(events: List<Event>, now: Instant): List<Activity> {
        // La acelasi moment, sfarsitul de tura se aplica inaintea unei stari noi.
        // Introducerea manuala incepe exact la momentul opririi; in ordine inversa,
        // oprirea ar inchide imediat repausul declarat, cu durata zero.
        val effective = applyCorrections(events).sortedWith(
            compareBy<Event>({ it.occurredAt }, { if (it.type == EventType.SHIFT_ENDED) 0 else 1 })
        )
        val activities = mutableListOf<Activity>()

        var openIndex = -1

        for (event in effective) {
            when (event.type) {

                EventType.STATUS_CHANGED -> {
                    val payload = event.payload as? EventPayload.StatusChanged ?: continue

                    // Un eveniment cu acelasi marcaj de timp ca perioada deschisa
                    // ar produce o perioada de durata zero; se inlocuieste.
                    if (openIndex >= 0) {
                        val open = activities[openIndex]
                        if (open.start == event.occurredAt) {
                            activities[openIndex] = open.copy(
                                uuid = event.uuid,
                                status = payload.status
                            )
                            continue
                        }
                        activities[openIndex] = open.copy(end = event.occurredAt)
                    }

                    activities += Activity(
                        uuid = event.uuid,
                        status = payload.status,
                        start = event.occurredAt,
                        end = null
                    )
                    openIndex = activities.lastIndex
                }

                EventType.SHIFT_ENDED -> {
                    if (openIndex >= 0) {
                        activities[openIndex] = activities[openIndex].copy(end = event.occurredAt)
                        openIndex = -1
                    }
                }

                // Nu influenteaza perioadele.
                EventType.SHIFT_STARTED,
                EventType.HISTORY_DECLARED,
                EventType.CORRECTION -> Unit
            }
        }

        // Perioadele cu durata nula nu au sens; apar cand doua evenimente
        // ajung in aceeasi milisecunda.
        return activities.filter { it.end == null || it.end != it.start }
    }

    /**
     * Aplica evenimentele de corectie emise de dispecer.
     *
     * Corectia nu sterge originalul — il inlocuieste doar la calcul. Ambele
     * raman in jurnal, iar istoricul complet le arata pe amandoua (CF36).
     */
    private fun applyCorrections(events: List<Event>): List<Event> {
        val corrections = events
            .filter { it.type == EventType.CORRECTION && it.correctsUuid != null }
            .associateBy { it.correctsUuid!! }

        if (corrections.isEmpty()) return events

        return events.mapNotNull { event ->
            when {
                event.type == EventType.CORRECTION -> null
                corrections.containsKey(event.uuid) -> {
                    val correction = corrections.getValue(event.uuid)
                    event.copy(
                        type = correction.payloadType(event.type),
                        payload = correction.payload,
                        occurredAt = correction.occurredAt
                    )
                }
                else -> event
            }
        }
    }

    private fun Event.payloadType(fallback: EventType): EventType = when (payload) {
        is EventPayload.StatusChanged -> EventType.STATUS_CHANGED
        is EventPayload.ShiftStarted -> EventType.SHIFT_STARTED
        is EventPayload.ShiftEnded -> EventType.SHIFT_ENDED
        is EventPayload.HistoryDeclared -> EventType.HISTORY_DECLARED
        EventPayload.Empty -> fallback
    }
}
