package ro.upt.tahoapp.domain.rules

import ro.upt.tahoapp.domain.model.Activity
import ro.upt.tahoapp.domain.model.DriverStatus
import ro.upt.tahoapp.domain.model.Violation
import ro.upt.tahoapp.domain.model.ViolationType
import java.time.Duration
import java.time.Instant

enum class RestKind {
    DAILY_REDUCED,    // cel putin 9 ore, sub 11
    DAILY_REGULAR,    // cel putin 11 ore
    WEEKLY_REDUCED,   // cel putin 24 de ore
    WEEKLY_REGULAR    // cel putin 45 de ore
}

data class RestPeriod(
    val start: Instant,
    val end: Instant?,
    val duration: Duration,
    val kind: RestKind
) {
    val isWeekly: Boolean
        get() = kind == RestKind.WEEKLY_REDUCED || kind == RestKind.WEEKLY_REGULAR
}

data class RestAnalysisResult(
    val restPeriods: List<RestPeriod>,

    /** Repausuri zilnice reduse folosite de la ultimul repaus saptamanal. */
    val reducedDailyRestsUsed: Int,

    val lastDailyRestEnd: Instant?,
    val lastWeeklyRestEnd: Instant?,

    /** De cat timp nu a mai avut loc un repaus saptamanal. */
    val sinceLastWeeklyRest: Duration?,

    /** Datoriile de repaus rezultate din repausurile saptamanale reduse. */
    val compensations: List<WeeklyRestCompensation>,

    val violations: List<Violation>
) {
    val reducedDailyRestsRemaining: Int
        get() = (RegulationLimits.REDUCED_DAILY_RESTS_MAX - reducedDailyRestsUsed)
            .coerceAtLeast(0)

    /** Compensarile inca neachitate. */
    val pendingCompensations: List<WeeklyRestCompensation>
        get() = compensations.filterNot { it.isCompensated }

    /** Totalul de repaus datorat. */
    val compensationOwed: Duration
        get() = pendingCompensations.fold(Duration.ZERO) { total, c -> total + c.deficit }

    /**
     * Cea mai lunga perioada neintrerupta de repaus de care are nevoie soferul
     * pentru a achita o datorie. Compensarea se ia in bloc, deci datoriile nu
     * se cumuleaza intr-un singur repaus: conteaza cea mai mare.
     */
    val longestRequiredRestBlock: Duration
        get() = pendingCompensations.maxOfOrNull { it.requiredRestBlock } ?: Duration.ZERO

    /** Cel mai apropiat termen de achitare. */
    val nearestCompensationDeadline: Instant?
        get() = pendingCompensations.minOfOrNull { it.deadline }
}

/**
 * Analizeaza repausurile zilnice si saptamanale (art. 8 din Regulamentul 561/2006).
 *
 * Regulile verificate:
 *
 * - repausul zilnic normal este de 11 ore; poate fi redus la minimum 9,
 *   dar de cel mult trei ori intre doua repausuri saptamanale;
 * - un repaus zilnic trebuie sa inceapa in maximum 24 de ore de la sfarsitul
 *   celui precedent;
 * - repausul saptamanal este de 45 de ore, reductibil la 24, si trebuie sa
 *   inceapa cel tarziu dupa sase perioade de 24 de ore de la sfarsitul
 *   celui anterior.
 *
 * Calculeaza si datoria de repaus lasata de un repaus saptamanal redus, cu
 * termenul pana la care trebuie achitata. Detectarea achitarii ramane o
 * aproximare, pentru ca regulamentul cere ca soferul sa desemneze perioada
 * compensatorie, iar aceasta intentie nu se poate masura.
 */
object RestAnalyzer {

    /** Intervalul maxim intre sfarsitul unui repaus zilnic si inceputul urmatorului. */
    private val DAILY_REST_WINDOW = Duration.ofHours(24)

    /** Sase perioade de 24 de ore, conform art. 8 alin. (6). */
    private val WEEKLY_REST_WINDOW = Duration.ofHours(144)

    fun analyze(activities: List<Activity>, now: Instant): RestAnalysisResult {
        val sorted = activities.sortedBy { it.start }

        val rests = sorted
            .filter { it.status == DriverStatus.REST }
            .mapNotNull { activity ->
                val length = activity.duration(now)
                classify(length)?.let { kind ->
                    RestPeriod(activity.start, activity.end, length, kind)
                }
            }

        val violations = mutableListOf<Violation>()

        // --- repausuri zilnice reduse, numarate intre repausurile saptamanale ---
        var reducedUsed = 0
        for (rest in rests) {
            when {
                rest.isWeekly -> reducedUsed = 0
                rest.kind == RestKind.DAILY_REDUCED -> {
                    reducedUsed++
                    if (reducedUsed > RegulationLimits.REDUCED_DAILY_RESTS_MAX) {
                        violations += Violation(
                            type = ViolationType.INSUFFICIENT_DAILY_REST,
                            occurredAt = rest.start,
                            limit = RegulationLimits.DAILY_REST_REGULAR,
                            actual = rest.duration
                        )
                    }
                }
            }
        }

        // --- intervalul dintre repausurile zilnice ---
        var previousEnd: Instant? = null
        for (rest in rests) {
            val end = previousEnd
            if (end != null) {
                val gap = Duration.between(end, rest.start)
                if (gap > DAILY_REST_WINDOW) {
                    violations += Violation(
                        type = ViolationType.INSUFFICIENT_DAILY_REST,
                        occurredAt = end.plus(DAILY_REST_WINDOW),
                        limit = DAILY_REST_WINDOW,
                        actual = gap
                    )
                }
            }
            previousEnd = rest.end ?: now
        }

        // --- intervalul pana la repausul saptamanal ---
        val lastWeekly = rests.lastOrNull { it.isWeekly }
        val lastWeeklyEnd: Instant? = lastWeekly?.let { it.end ?: now }
        var sinceWeekly: Duration? = null

        if (lastWeeklyEnd != null) {
            val elapsed = Duration.between(lastWeeklyEnd, now)
            sinceWeekly = elapsed
            if (elapsed > WEEKLY_REST_WINDOW) {
                violations += Violation(
                    type = ViolationType.INSUFFICIENT_WEEKLY_REST,
                    occurredAt = lastWeeklyEnd.plus(WEEKLY_REST_WINDOW),
                    limit = WEEKLY_REST_WINDOW,
                    actual = elapsed
                )
            }
        }

        val compensations = buildCompensations(rests, now)

        return RestAnalysisResult(
            restPeriods = rests,
            reducedDailyRestsUsed = reducedUsed,
            lastDailyRestEnd = rests.lastOrNull { !it.isWeekly }?.end,
            lastWeeklyRestEnd = lastWeeklyEnd,
            sinceLastWeeklyRest = sinceWeekly,
            compensations = compensations,
            violations = violations
        )
    }

    /**
     * Determina datoriile de repaus lasate de repausurile saptamanale reduse
     * si incearca sa stabileasca daca au fost achitate.
     *
     * Detectarea achitarii este o aproximare asumata: regulamentul cere ca
     * soferul sa **desemneze** perioada compensatorie, ceea ce niciun senzor
     * nu poate afla. Se considera achitata o datorie daca, inainte de termen,
     * a existat un repaus neintrerupt de cel putin [WeeklyRestCompensation.requiredRestBlock].
     * Aplicatia semnaleaza situatia; decizia formala ramane a soferului.
     */
    private fun buildCompensations(
        rests: List<RestPeriod>,
        now: Instant
    ): List<WeeklyRestCompensation> = weeklyRests(rests)
        // Un repaus inca in desfasurare nu e redus: poate ajunge la 45 de ore.
        // Fara conditia asta, la 25 de ore de repaus aparea o datorie de 20.
        .filter { it.end != null && it.duration < RegulationLimits.WEEKLY_REST_REGULAR }
        .map { reduced ->
            val deficit = RegulationLimits.WEEKLY_REST_REGULAR.minus(reduced.duration)

            // "Inainte de sfarsitul celei de-a treia saptamani urmatoare"
            var week = CalendarWeek.containing(reduced.start)
            repeat(3) { week = week.next() }
            val deadline = week.end

            val requiredBlock = deficit.plus(RegulationLimits.DAILY_REST_REDUCED)
            val payment = rests.firstOrNull { candidate ->
                candidate.start.isAfter(reduced.end ?: now) &&
                    candidate.start.isBefore(deadline) &&
                    candidate.duration >= requiredBlock
            }

            WeeklyRestCompensation(
                reducedRestStart = reduced.start,
                reducedRestDuration = reduced.duration,
                deficit = deficit,
                deadline = deadline,
                compensatedAt = payment?.end ?: payment?.let { now }
            )
        }

    /**
     * Repausul saptamanal al fiecarei saptamani calendaristice.
     *
     * Se ia cel mai lung repaus de peste 24 de ore din saptamana respectiva.
     * Fara aceasta restrictie, un bloc compensator de 30 de ore ar fi socotit
     * el insusi drept repaus saptamanal redus si ar genera o noua datorie, in
     * cascada: achitarea unei datorii ar crea alta, la nesfarsit.
     */
    private fun weeklyRests(rests: List<RestPeriod>): List<RestPeriod> = rests
        .filter { it.isWeekly }
        .groupBy { CalendarWeek.containing(it.start).start }
        .values
        .mapNotNull { inWeek -> inWeek.maxByOrNull { it.duration } }
        .sortedBy { it.start }

    private fun classify(length: Duration): RestKind? = when {
        length >= RegulationLimits.WEEKLY_REST_REGULAR -> RestKind.WEEKLY_REGULAR
        length >= RegulationLimits.WEEKLY_REST_REDUCED -> RestKind.WEEKLY_REDUCED
        length >= RegulationLimits.DAILY_REST_REGULAR -> RestKind.DAILY_REGULAR
        length >= RegulationLimits.DAILY_REST_REDUCED -> RestKind.DAILY_REDUCED
        else -> null   // pauza, nu repaus
    }
}
