package ro.upt.tahoapp.domain.projection

import ro.upt.tahoapp.domain.model.ActivitySource
import ro.upt.tahoapp.domain.model.DriverStatus
import ro.upt.tahoapp.domain.model.Event
import ro.upt.tahoapp.domain.model.EventPayload
import ro.upt.tahoapp.domain.model.EventType
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

/** Un interval fara date: de la sfarsitul unei ture la inceputul urmatoarei. */
data class Gap(
    val start: Instant,
    val end: Instant,
    /** Adevarat daca tura a fost inchisa de aplicatie, dupa o intrerupere, nu de sofer. */
    val automatic: Boolean
) {
    val duration: Duration get() = Duration.between(start, end)
}

/** O activitate declarata de sofer pentru o parte dintr-un interval fara date. */
data class ManualSegment(val status: DriverStatus, val start: Instant, val end: Instant)

/**
 * Intervalele fara date si completarea lor manuala.
 *
 * ## Modelul: cartela tahografului
 *
 * „Opreste” corespunde scoaterii cartelei: tura se inchide, GPS-ul se opreste,
 * iar drumul spre casa nu se mai inregistreaza. „Porneste” corespunde
 * introducerii ei: ca la tahograf, soferul este intrebat ce a facut intre timp,
 * iar raspunsul se scrie in jurnal ca activitate introdusa manual.
 *
 * Fara aceasta completare, intervalul ramanea gol — nici condus, nici repaus.
 * Motorul de reguli numara ca repaus numai perioadele marcate explicit, deci a
 * doua zi contorul de 4h30 continua de unde ramasese, ziua de condus nu se
 * inchidea, iar dupa 24 de ore aparea o incalcare falsa de repaus zilnic.
 *
 * ## Intreruperile
 *
 * Acelasi mecanism trateaza oprirea serviciului de catre sistem. Cand serviciul
 * reporneste dupa mai mult de [INTERRUPTION_MIN] de tacere, tura se inchide
 * automat la ultimul semn de viata si se redeschide acum. Perioada in curs —
 * de exemplu un condus — nu se mai prelungeste peste tot golul, cum s-a
 * intamplat pe 22.09.2026 (defectul D1), iar golul apare ca interval de completat.
 *
 * ## Cum se recunoaste un interval completat
 *
 * Completarea adauga evenimente `STATUS_CHANGED` cu sursa `MANUAL`, primul la
 * exact momentul de inceput al intervalului. Jurnalul ramane neatins (DA-7):
 * nimic nu se modifica, se adauga doar fapte noi, marcate ca declarate.
 *
 * Clasa nu depinde de Android, deci poate fi testata unitar.
 */
object Gaps {

    /** Un interval mai scurt nu se cere completat: o oprire si o pornire imediata. */
    val MANUAL_ENTRY_MIN: Duration = Duration.ofMinutes(1)

    /** Peste aceasta tacere a serviciului, reluarea se trateaza ca o tura noua. */
    val INTERRUPTION_MIN: Duration = Duration.ofMinutes(5)

    /** Ce se poate declara manual. Condusul nu: el se masoara, nu se declara. */
    val DECLARABLE = listOf(DriverStatus.REST, DriverStatus.WORK, DriverStatus.AVAILABILITY)

    /** Intervalele inchise — cu tura urmatoare deja pornita — care nu au fost completate. */
    fun pending(events: List<Event>): List<Gap> {
        val sorted = events.sortedBy { it.occurredAt }
        val result = mutableListOf<Gap>()

        sorted.forEachIndexed { i, e ->
            if (e.type != EventType.SHIFT_ENDED) return@forEachIndexed
            val next = sorted.subList(i + 1, sorted.size)
                .firstOrNull { it.type == EventType.SHIFT_STARTED } ?: return@forEachIndexed

            val gap = Gap(e.occurredAt, next.occurredAt, e.isAutomaticEnd())
            if (gap.duration >= MANUAL_ENTRY_MIN && !isFilled(sorted, gap.start)) result += gap
        }
        return result
    }

    /** Intervalul deschis de ultima tura incheiata, pana acum; null daca tura e deschisa. */
    fun openGap(events: List<Event>, now: Instant): Gap? {
        val lastShift = events
            .filter { it.type == EventType.SHIFT_ENDED || it.type == EventType.SHIFT_STARTED }
            .maxByOrNull { it.occurredAt } ?: return null
        if (lastShift.type != EventType.SHIFT_ENDED) return null

        val gap = Gap(lastShift.occurredAt, now, lastShift.isAutomaticEnd())
        return gap.takeIf { it.duration >= MANUAL_ENTRY_MIN }
    }

    /**
     * Adevarat daca tura curenta abia a inceput: nicio stare nu a fost
     * consemnata dupa ultimul `SHIFT_STARTED`. Atunci serviciul porneste din
     * repaus, nu reia starea turei precedente.
     */
    fun isFreshShift(events: List<Event>): Boolean {
        val lastStart = events.filter { it.type == EventType.SHIFT_STARTED }
            .maxByOrNull { it.occurredAt } ?: return false
        val lastStatus = events.filter { it.type == EventType.STATUS_CHANGED }
            .maxByOrNull { it.occurredAt } ?: return true
        return lastStatus.occurredAt.isBefore(lastStart.occurredAt)
    }

    /**
     * Primul moment de dupa [after] la care ceasul local arata [hour]:[minute].
     *
     * Intervalul poate trece peste miezul noptii, deci ora scrisa de sofer se
     * intelege ca prima aparitie a ei dupa sfarsitul segmentului precedent.
     */
    fun resolveEnd(after: Instant, hour: Int, minute: Int, zone: ZoneId): Instant {
        val local = after.atZone(zone)
        var candidate = local.toLocalDate().atTime(hour, minute).atZone(zone)
        if (!candidate.toInstant().isAfter(after)) candidate = candidate.plusDays(1)
        return candidate.toInstant()
    }

    /**
     * Transforma alegerile soferului in segmente.
     *
     * @param choices activitatea si sfarsitul fiecarui segment; sfarsitul
     *   ultimului este null — el se termina odata cu intervalul
     * @return segmentele, sau null daca alegerile nu acopera intervalul exact,
     *   in ordine, fara suprapuneri
     */
    fun segments(gap: Gap, choices: List<Pair<DriverStatus, Instant?>>): List<ManualSegment>? {
        if (choices.isEmpty()) return null
        if (choices.any { it.first !in DECLARABLE }) return null

        val result = mutableListOf<ManualSegment>()
        var start = gap.start
        choices.forEachIndexed { i, (status, end) ->
            val last = i == choices.lastIndex
            val segmentEnd = if (last) gap.end else end ?: return null
            if (!segmentEnd.isAfter(start)) return null
            if (!last && !segmentEnd.isBefore(gap.end)) return null
            result += ManualSegment(status, start, segmentEnd)
            start = segmentEnd
        }
        return result
    }

    private fun isFilled(events: List<Event>, start: Instant): Boolean = events.any {
        it.type == EventType.STATUS_CHANGED &&
            it.occurredAt == start &&
            (it.payload as? EventPayload.StatusChanged)?.source == ActivitySource.MANUAL
    }

    private fun Event.isAutomaticEnd(): Boolean =
        (payload as? EventPayload.ShiftEnded)?.automatic == true
}
