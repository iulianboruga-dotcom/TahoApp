package ro.upt.tahoapp.domain.rules

import ro.upt.tahoapp.domain.model.Activity
import ro.upt.tahoapp.domain.model.DriverStatus
import ro.upt.tahoapp.domain.model.Violation
import ro.upt.tahoapp.domain.model.ViolationType
import java.time.Duration
import java.time.Instant

/**
 * Rezultatul analizei condusului continuu (art. 7 din Regulamentul 561/2006).
 */
data class ContinuousDrivingResult(

    /** Timp de conducere acumulat de la ultima pauza valida. */
    val accumulated: Duration,

    /** Cand a inceput seria curenta de condus; nul daca soferul nu conduce de la ultima pauza. */
    val stretchStart: Instant?,

    /** Cand s-a incheiat ultima pauza valida. */
    val lastBreakEnd: Instant?,

    /**
     * Adevarat daca s-a luat prima parte a unei pauze fractionate
     * (cel putin 15 minute) si se asteapta a doua parte, de cel putin 30.
     */
    val splitBreakPending: Boolean,

    val violations: List<Violation>
) {
    val remaining: Duration
        get() = RegulationLimits.CONTINUOUS_DRIVING_MAX.minus(accumulated)
            .coerceAtLeast(Duration.ZERO)

    val limitExceeded: Boolean
        get() = accumulated > RegulationLimits.CONTINUOUS_DRIVING_MAX
}

/**
 * Calculeaza timpul de conducere neintrerupta si stabileste cand a fost
 * indeplinita obligatia de pauza.
 *
 * Regula, in cuvintele regulamentului: dupa 4 ore si jumatate de conducere,
 * soferul trebuie sa faca o pauza neintrerupta de cel putin 45 de minute,
 * care poate fi inlocuita cu o pauza de cel putin 15 minute urmata de una
 * de cel putin 30 de minute.
 *
 * Trei capcane, toate acoperite de teste:
 *
 * 1. **Ordinea partilor conteaza.** 15 + 30 este valid; 30 + 15 nu este.
 *    Regulamentul o spune explicit, iar o implementare care insumeaza
 *    duratele fara sa verifice ordinea accepta gresit a doua varianta.
 *
 * 2. **Pauza = repaus sau disponibilitate, ca la tahograf.** Contorul de
 *    condus continuu al tahografului digital (anexa IC la Reg. 2016/799,
 *    „cumulative break time”) aduna ca pauza perioadele de REPAUS si de
 *    DISPONIBILITATE de cel putin 15 minute; asa le numara si controalele.
 *    Perioadele alaturate de repaus si disponibilitate formeaza o singura
 *    pauza. O oprire in care soferul descarca marfa este [DriverStatus.WORK]:
 *    opreste acumularea timpului de condus, dar nu reseteaza contorul.
 *
 * 3. **O oprire scurta nu reseteaza nimic.** Douazeci de minute la semafor
 *    sau in trafic nu indeplinesc nicio conditie.
 *
 * Functia este pura: momentul curent se transmite ca parametru.
 */
object ContinuousDrivingAnalyzer {

    fun analyze(activities: List<Activity>, now: Instant): ContinuousDrivingResult {
        var accumulated = Duration.ZERO
        var stretchStart: Instant? = null
        var lastBreakEnd: Instant? = null
        var splitPending = false

        // Momentul exact la care s-a depasit limita in seria curenta.
        var crossedAt: Instant? = null
        val violations = mutableListOf<Violation>()

        fun closeStretch() {
            val crossing = crossedAt ?: return
            violations += Violation(
                type = ViolationType.CONTINUOUS_DRIVING,
                occurredAt = crossing,
                limit = RegulationLimits.CONTINUOUS_DRIVING_MAX,
                actual = accumulated
            )
        }

        for (activity in mergeBreaks(activities.sortedBy { it.start })) {
            val length = activity.duration(now)

            when (activity.status) {

                DriverStatus.DRIVING -> {
                    if (stretchStart == null) stretchStart = activity.start

                    // Momentul depasirii se calculeaza in interiorul perioadei,
                    // nu la sfarsitul ei: limita se atinge in timpul condusului.
                    if (crossedAt == null) {
                        val untilLimit = RegulationLimits.CONTINUOUS_DRIVING_MAX.minus(accumulated)
                        if (length > untilLimit) {
                            crossedAt = activity.start.plus(untilLimit)
                        }
                    }
                    accumulated += length
                }

                DriverStatus.REST -> {
                    val isFullBreak = length >= RegulationLimits.BREAK_MIN
                    val completesSplit = splitPending &&
                        length >= RegulationLimits.BREAK_SPLIT_SECOND_MIN

                    when {
                        isFullBreak || completesSplit -> {
                            closeStretch()
                            accumulated = Duration.ZERO
                            stretchStart = null
                            crossedAt = null
                            splitPending = false
                            lastBreakEnd = activity.end ?: now
                        }

                        length >= RegulationLimits.BREAK_SPLIT_FIRST_MIN -> {
                            // Prima parte a unei pauze fractionate.
                            splitPending = true
                        }

                        // Sub 15 minute: nu indeplineste nicio conditie.
                        else -> Unit
                    }
                }

                // Munca opreste acumularea, dar nu reseteaza. (Disponibilitatea a
                // devenit pauza in mergeBreaks.)
                DriverStatus.WORK, DriverStatus.AVAILABILITY -> Unit
            }
        }

        closeStretch()

        return ContinuousDrivingResult(
            accumulated = accumulated,
            stretchStart = stretchStart,
            lastBreakEnd = lastBreakEnd,
            splitBreakPending = splitPending,
            violations = violations
        )
    }

    /**
     * Disponibilitatea devine pauza, iar perioadele de pauza lipite una de alta
     * (repaus + disponibilitate, de exemplu) se unesc intr-una singura.
     */
    private fun mergeBreaks(sorted: List<Activity>): List<Activity> {
        val out = mutableListOf<Activity>()
        for (a in sorted) {
            val asBreak = if (a.status == DriverStatus.AVAILABILITY) a.copy(status = DriverStatus.REST) else a
            val prev = out.lastOrNull()
            if (asBreak.status == DriverStatus.REST && prev != null && prev.status == DriverStatus.REST &&
                prev.end != null && !prev.end.isBefore(asBreak.start)
            ) {
                out[out.lastIndex] = prev.copy(end = asBreak.end?.let { if (it.isAfter(prev.end)) it else prev.end })
            } else out += asBreak
        }
        return out
    }

}
