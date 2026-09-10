package ro.upt.tahoapp.domain.rules

import ro.upt.tahoapp.domain.model.Activity
import ro.upt.tahoapp.domain.model.CarriedOverHours
import ro.upt.tahoapp.domain.model.ComplianceState
import ro.upt.tahoapp.domain.model.DriverStatus
import java.time.Duration
import java.time.Instant

/**
 * Implementarea Regulamentului (CE) nr. 561/2006.
 *
 * Reuneste cele trei analize specializate intr-o singura evaluare:
 * conducerea continua (art. 7), limitele de conducere (art. 6) si repausul
 * (art. 8).
 *
 * Functia [evaluate] este **pura**: nu citeste ceasul sistemului, nu atinge
 * baza de date si nu are stare interna. Momentul evaluarii se transmite ca
 * parametru, tocmai pentru ca testele sa poata reproduce orice situatie, de
 * la o cursa de noapte pana la o saptamana intreaga de transport.
 *
 * Aceasta este si conditia care face posibila cerinta CN4: recalcularea
 * completa se face in memorie, fara operatii de intrare/iesire.
 */
class RuleEngine561 : ComplianceCalculator {

    override fun evaluate(
        activities: List<Activity>,
        carriedOver: CarriedOverHours,
        now: Instant
    ): ComplianceState {

        val sorted = activities.sortedBy { it.start }

        val continuous = ContinuousDrivingAnalyzer.analyze(sorted, now)
        val limits = DrivingLimitsAnalyzer.analyze(sorted, carriedOver, now)
        val rest = RestAnalyzer.analyze(sorted, now)

        val current = sorted.lastOrNull()

        return ComplianceState(
            evaluatedAt = now,
            currentStatus = current?.status ?: DriverStatus.REST,
            currentStatusSince = current?.start ?: now,

            continuousDriving = continuous.accumulated,
            dailyDriving = limits.dailyDriving,
            weeklyDriving = limits.weeklyDriving,
            biweeklyDriving = limits.biweeklyDriving,

            dailyLimit = limits.dailyLimit,
            dailyExtensionsUsed = limits.extensionsUsedThisWeek,

            remainingContinuous = continuous.remaining,
            remainingDaily = limits.remainingDaily,
            remainingWeekly = limits.remainingWeekly,
            remainingBiweekly = limits.remainingBiweekly,

            // Cat timp istoricul dinaintea instalarii nu a fost declarat,
            // contoarele saptamanale sunt subevaluate (CF31).
            weeklyFiguresApproximate = !carriedOver.declared,
            dailyFiguresImplausible = limits.dailyPeriodImplausible,

            restCompensationOwed = rest.compensationOwed,
            restCompensationBlock = rest.longestRequiredRestBlock,
            restCompensationDeadline = rest.nearestCompensationDeadline,

            violations = (continuous.violations + limits.violations + rest.violations)
                .sortedBy { it.occurredAt }
        )
    }

    /**
     * Fereastra de activitati necesara pentru o evaluare corecta.
     *
     * Limita bisaptamanala priveste doua saptamani calendaristice, iar o
     * perioada de conducere poate incepe inaintea lor. Trei saptamani acopera
     * orice situatie, pastrand calculul rapid chiar si dupa ani de utilizare.
     */
    fun requiredWindow(now: Instant): Instant =
        CalendarWeek.containing(now).previous().start.minus(Duration.ofDays(7))
}
