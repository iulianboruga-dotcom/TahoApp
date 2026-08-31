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

    val violations: List<Violation>
) {
    val reducedDailyRestsRemaining: Int
        get() = (RegulationLimits.REDUCED_DAILY_RESTS_MAX - reducedDailyRestsUsed)
            .coerceAtLeast(0)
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
 * Ce nu verifica, deliberat: compensarea repausurilor saptamanale reduse, care
 * se poate face pana la sfarsitul celei de-a treia saptamani urmatoare si
 * depinde de intentia soferului, nu de datele masurate. Este consemnata ca
 * limitare cunoscuta in documentatie.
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

        return RestAnalysisResult(
            restPeriods = rests,
            reducedDailyRestsUsed = reducedUsed,
            lastDailyRestEnd = rests.lastOrNull { !it.isWeekly }?.end,
            lastWeeklyRestEnd = lastWeeklyEnd,
            sinceLastWeeklyRest = sinceWeekly,
            violations = violations
        )
    }

    private fun classify(length: Duration): RestKind? = when {
        length >= RegulationLimits.WEEKLY_REST_REGULAR -> RestKind.WEEKLY_REGULAR
        length >= RegulationLimits.WEEKLY_REST_REDUCED -> RestKind.WEEKLY_REDUCED
        length >= RegulationLimits.DAILY_REST_REGULAR -> RestKind.DAILY_REGULAR
        length >= RegulationLimits.DAILY_REST_REDUCED -> RestKind.DAILY_REDUCED
        else -> null   // pauza, nu repaus
    }
}
