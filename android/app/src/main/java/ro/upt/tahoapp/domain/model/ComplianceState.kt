package ro.upt.tahoapp.domain.model

import java.time.Duration
import java.time.Instant

/**
 * Situatia completa a soferului la un moment dat.
 *
 * Este rezultatul unei functii pure: aceleasi activitati si acelasi moment
 * produc intotdeauna acelasi rezultat. Momentul se transmite ca parametru,
 * nu se citeste din ceasul sistemului, tocmai pentru ca testele sa poata
 * simula orice situatie.
 */
data class ComplianceState(
    val evaluatedAt: Instant,
    val currentStatus: DriverStatus,

    /** De cat timp dureaza starea curenta. */
    val currentStatusSince: Instant,

    val continuousDriving: Duration,
    val dailyDriving: Duration,
    val weeklyDriving: Duration,
    val biweeklyDriving: Duration,

    /** 9 ore, sau 10 daca soferul mai are extensii disponibile saptamana aceasta. */
    val dailyLimit: Duration,
    val dailyExtensionsUsed: Int,

    val remainingContinuous: Duration,
    val remainingDaily: Duration,
    val remainingWeekly: Duration,
    val remainingBiweekly: Duration,

    /** Adevarat cat timp istoricul anterior instalarii nu a fost declarat. */
    val weeklyFiguresApproximate: Boolean,

    /**
     * Adevarat cand perioada de conducere in curs dureaza de peste 24 de ore.
     *
     * Semnaleaza o anomalie de inregistrare, nu o incalcare: nimeni nu conduce
     * 28 de ore fara repaus. Cifrele zilnice trebuie prezentate ca nesigure.
     */
    val dailyFiguresImplausible: Boolean = false,

    /** Repaus datorat pentru repausurile saptamanale reduse; zero daca nu exista. */
    val restCompensationOwed: Duration = Duration.ZERO,

    /**
     * Cea mai lunga perioada neintrerupta de repaus necesara pentru a achita
     * o datorie. Include cele 9 ore de care compensarea trebuie sa fie atasata.
     */
    val restCompensationBlock: Duration = Duration.ZERO,

    /** Termenul cel mai apropiat de achitare a unei datorii de repaus. */
    val restCompensationDeadline: Instant? = null,

    val violations: List<Violation>
) {
    val hasRestDebt: Boolean get() = restCompensationOwed > Duration.ZERO
    /**
     * Cat mai poate conduce efectiv, tinand cont de toate limitele simultan.
     *
     * Este singura cifra care conteaza pentru sofer. Un sofer care a condus
     * 40 de ore saptamana trecuta nu are 56 de ore disponibile saptamana
     * aceasta, ci 50, pentru ca limita bisaptamanala il taie mai devreme.
     */
    val remainingEffective: Duration
        get() = minOf(
            remainingContinuous,
            remainingDaily,
            remainingWeekly,
            remainingBiweekly
        ).coerceAtLeast(Duration.ZERO)

    /** Care dintre limite este cea care restrange efectiv. */
    val bindingLimit: LimitKind
        get() = when (remainingEffective) {
            remainingContinuous -> LimitKind.CONTINUOUS
            remainingDaily -> LimitKind.DAILY
            remainingWeekly -> LimitKind.WEEKLY
            else -> LimitKind.BIWEEKLY
        }

    val hasViolations: Boolean get() = violations.isNotEmpty()
}

enum class LimitKind { CONTINUOUS, DAILY, WEEKLY, BIWEEKLY }
