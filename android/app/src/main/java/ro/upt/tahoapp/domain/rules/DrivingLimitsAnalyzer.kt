package ro.upt.tahoapp.domain.rules

import ro.upt.tahoapp.domain.model.Activity
import ro.upt.tahoapp.domain.model.CarriedOverHours
import ro.upt.tahoapp.domain.model.DriverStatus
import ro.upt.tahoapp.domain.model.Violation
import ro.upt.tahoapp.domain.model.ViolationType
import ro.upt.tahoapp.domain.model.drivingWithin
import java.time.Duration
import java.time.Instant

/**
 * O perioada de conducere zilnica, in sensul art. 4 lit. (k) din regulament:
 * timpul de conducere acumulat intre sfarsitul unui repaus zilnic si inceputul
 * urmatorului.
 *
 * Nu corespunde zilei calendaristice. O cursa care porneste marti la ora 22:00
 * si se incheie miercuri la ora 6:00 formeaza o singura perioada de conducere.
 */
data class DailyPeriod(
    val start: Instant,
    val end: Instant?,
    val driving: Duration,
    val limit: Duration,
    val usedExtension: Boolean,

    /** Momentul in care conducerea a depasit limita; nul daca nu a depasit-o. */
    val exceededAt: Instant? = null
) {
    val isCurrent: Boolean get() = end == null
    val exceeded: Boolean get() = driving > limit
    val remaining: Duration get() = limit.minus(driving).coerceAtLeast(Duration.ZERO)
}

data class DrivingLimitsResult(
    val dailyPeriods: List<DailyPeriod>,
    val currentDaily: DailyPeriod?,
    val extensionsUsedThisWeek: Int,
    val weeklyDriving: Duration,
    val biweeklyDriving: Duration,
    val violations: List<Violation>,

    /**
     * Adevarat daca perioada de conducere in curs dureaza de peste 24 de ore.
     *
     * Nu este un fapt juridic, ci semnul ca ceva nu s-a inregistrat corect:
     * fie a lipsit un repaus zilnic, fie detectarea a esuat. Interfata trebuie
     * sa marcheze cifrele ca fiind nesigure, in loc sa afiseze un total absurd.
     */
    val dailyPeriodImplausible: Boolean = false
) {
    val dailyDriving: Duration
        get() = currentDaily?.driving ?: Duration.ZERO

    val dailyLimit: Duration
        get() = currentDaily?.limit ?: RegulationLimits.DAILY_DRIVING_MAX

    val extensionsRemaining: Int
        get() = (RegulationLimits.DAILY_EXTENSIONS_PER_WEEK - extensionsUsedThisWeek)
            .coerceAtLeast(0)

    val remainingDaily: Duration
        get() = dailyLimit.minus(dailyDriving).coerceAtLeast(Duration.ZERO)

    val remainingWeekly: Duration
        get() = RegulationLimits.WEEKLY_DRIVING_MAX.minus(weeklyDriving)
            .coerceAtLeast(Duration.ZERO)

    val remainingBiweekly: Duration
        get() = RegulationLimits.BIWEEKLY_DRIVING_MAX.minus(biweeklyDriving)
            .coerceAtLeast(Duration.ZERO)

}

/**
 * Calculeaza limitele de conducere zilnica, saptamanala si bisaptamanala
 * (art. 6 din Regulamentul 561/2006).
 *
 * Trei aspecte in care implementarea naiva greseste:
 *
 * 1. **Ziua de conducere nu este ziua calendaristica.** Se masoara intre doua
 *    repausuri zilnice, deci o cursa de noapte apartine unei singure zile de
 *    conducere, chiar daca traverseaza miezul noptii.
 *
 * 2. **Saptamana este calendaristica, nu glisanta.** Contorul se reseteaza
 *    lunea la ora 00:00 UTC, indiferent de cat s-a condus in zilele precedente.
 *
 * 3. **Limita bisaptamanala poate fi mai restrictiva decat cea saptamanala.**
 *    Un sofer care a condus 40 de ore saptamana trecuta nu mai are 56 de ore
 *    disponibile, ci 50, pentru ca plafonul de 90 de ore il taie mai devreme.
 *
 * O incalcare se dateaza cu **momentul in care limita a fost depasita**, nu cu
 * momentul evaluarii. Altfel identitatea ei s-ar schimba la fiecare recalculare,
 * iar orice mecanism care o urmareste — notificarile, de exemplu — ar trata-o
 * de fiecare data ca pe una noua.
 */
object DrivingLimitsAnalyzer {

    /** Durata minima a unui repaus care incheie perioada de conducere zilnica. */
    private val DAILY_REST_THRESHOLD = RegulationLimits.DAILY_REST_REDUCED

    /** Peste aceasta durata, o perioada de conducere deschisa este o anomalie de date. */
    private val IMPLAUSIBLE_DAY: Duration = Duration.ofHours(24)

    fun analyze(
        activities: List<Activity>,
        carriedOver: CarriedOverHours,
        now: Instant
    ): DrivingLimitsResult {

        val sorted = activities.sortedBy { it.start }
        val week = CalendarWeek.containing(now)
        val biweek = week.withPrevious()

        val periods = buildDailyPeriods(sorted, now)
        val violations = mutableListOf<Violation>()

        // Extensiile la 10 ore se numara pe saptamana calendaristica in care
        // INCEPE perioada de conducere.
        //
        // Regulamentul nu precizeaza explicit ce se intampla cand o perioada de
        // conducere traverseaza granita dintre doua saptamani. S-a ales atribuirea
        // dupa momentul de inceput, pentru ca acela determina si bugetul de
        // extensii cunoscut soferului cand porneste la drum. Alegerea e
        // consemnata aici tocmai pentru ca nu decurge din text.
        val extensionsPerWeek = mutableMapOf<Instant, Int>()

        val evaluated = periods.map { period ->
            val periodWeek = CalendarWeek.containing(period.start).start
            val used = extensionsPerWeek.getOrDefault(periodWeek, 0)

            val limit = if (used < RegulationLimits.DAILY_EXTENSIONS_PER_WEEK) {
                RegulationLimits.DAILY_DRIVING_EXTENDED
            } else {
                RegulationLimits.DAILY_DRIVING_MAX
            }

            val usedExtension = period.driving > RegulationLimits.DAILY_DRIVING_MAX
            if (usedExtension) extensionsPerWeek[periodWeek] = used + 1

            val exceededAt = if (period.driving > limit) {
                crossingInstant(sorted, period.start, period.end ?: now, limit, Duration.ZERO, now)
            } else null

            val evaluatedPeriod = period.copy(
                limit = limit,
                usedExtension = usedExtension,
                exceededAt = exceededAt
            )

            if (evaluatedPeriod.exceeded) {
                violations += Violation(
                    type = ViolationType.DAILY_DRIVING,
                    occurredAt = exceededAt ?: evaluatedPeriod.end ?: period.start,
                    limit = limit,
                    actual = evaluatedPeriod.driving
                )
            }
            evaluatedPeriod
        }

        // Orele declarate manual acopera intervalul dinaintea instalarii (CF28-CF32).
        val weeklyDriving = sorted.drivingWithin(week.start, week.end, now)
            .plus(carriedOver.currentWeek)

        val biweeklyDriving = sorted.drivingWithin(biweek.start, biweek.end, now)
            .plus(carriedOver.currentWeek)
            .plus(carriedOver.previousWeek)

        if (weeklyDriving > RegulationLimits.WEEKLY_DRIVING_MAX) {
            violations += Violation(
                type = ViolationType.WEEKLY_DRIVING,
                occurredAt = crossingInstant(
                    sorted, week.start, week.end,
                    RegulationLimits.WEEKLY_DRIVING_MAX, carriedOver.currentWeek, now
                ) ?: week.start,
                limit = RegulationLimits.WEEKLY_DRIVING_MAX,
                actual = weeklyDriving
            )
        }

        if (biweeklyDriving > RegulationLimits.BIWEEKLY_DRIVING_MAX) {
            violations += Violation(
                type = ViolationType.BIWEEKLY_DRIVING,
                occurredAt = crossingInstant(
                    sorted, biweek.start, biweek.end,
                    RegulationLimits.BIWEEKLY_DRIVING_MAX,
                    carriedOver.currentWeek + carriedOver.previousWeek, now
                ) ?: biweek.start,
                limit = RegulationLimits.BIWEEKLY_DRIVING_MAX,
                actual = biweeklyDriving
            )
        }

        return DrivingLimitsResult(
            dailyPeriods = evaluated,
            currentDaily = evaluated.lastOrNull { it.isCurrent },
            extensionsUsedThisWeek = extensionsPerWeek.getOrDefault(week.start, 0),
            weeklyDriving = weeklyDriving,
            biweeklyDriving = biweeklyDriving,
            violations = violations,
            dailyPeriodImplausible = evaluated.lastOrNull { it.isCurrent }?.let {
                Duration.between(it.start, now) > IMPLAUSIBLE_DAY
            } ?: false
        )
    }

    /**
     * Momentul in care conducerea acumulata intr-un interval depaseste o limita.
     *
     * Se parcurg perioadele de conducere in ordine, adunand durata fiecareia.
     * Cand suma trece de limita, momentul cautat se afla **in interiorul**
     * perioadei curente: la inceputul ei, plus cat mai lipsea pana la limita.
     *
     * [alreadyAccumulated] permite includerea orelor declarate manual, care s-au
     * consumat inaintea oricarei perioade inregistrate.
     */
    private fun crossingInstant(
        activities: List<Activity>,
        from: Instant,
        to: Instant,
        limit: Duration,
        alreadyAccumulated: Duration,
        now: Instant
    ): Instant? {
        var accumulated = alreadyAccumulated
        if (accumulated > limit) return from

        for (activity in activities.filter { it.status.isDriving }) {
            val slice = activity.durationWithin(from, to, now)
            if (slice.isZero) continue

            if (accumulated + slice > limit) {
                val remaining = limit.minus(accumulated)
                return maxOf(activity.start, from).plus(remaining)
            }
            accumulated += slice
        }
        return null
    }

    /**
     * Imparte activitatile in perioade de conducere zilnica, separate de
     * repausurile de cel putin noua ore.
     */
    private fun buildDailyPeriods(sorted: List<Activity>, now: Instant): List<DailyPeriod> {
        val periods = mutableListOf<DailyPeriod>()

        var periodStart: Instant? = null
        var driving = Duration.ZERO

        fun close(at: Instant) {
            val begin = periodStart ?: return
            periods += DailyPeriod(
                start = begin,
                end = at,
                driving = driving,
                limit = RegulationLimits.DAILY_DRIVING_MAX,
                usedExtension = false
            )
            periodStart = null
            driving = Duration.ZERO
        }

        for (activity in sorted) {
            val length = activity.duration(now)

            if (activity.status == DriverStatus.REST && length >= DAILY_REST_THRESHOLD) {
                close(activity.start)
                continue
            }

            if (periodStart == null) periodStart = activity.start
            if (activity.status.isDriving) driving += length
        }

        // Perioada in curs ramane deschisa.
        periodStart?.let {
            periods += DailyPeriod(
                start = it,
                end = null,
                driving = driving,
                limit = RegulationLimits.DAILY_DRIVING_MAX,
                usedExtension = false
            )
        }

        return periods
    }
}
