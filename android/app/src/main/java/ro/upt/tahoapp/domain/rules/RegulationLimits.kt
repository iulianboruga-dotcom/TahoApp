package ro.upt.tahoapp.domain.rules

import java.time.Duration

/**
 * Limitele numerice din Regulamentul (CE) nr. 561/2006.
 *
 * Sunt grupate aici, cu trimitere la articolul care le impune, pentru ca
 * nicio valoare din regulament sa nu apara scrisa direct in cod. Daca
 * legislatia se schimba, se modifica un singur fisier.
 */
object RegulationLimits {

    // --- Art. 7: pauza in timpul conducerii ---

    /** Dupa aceasta durata de condus neintrerupt, pauza devine obligatorie. */
    val CONTINUOUS_DRIVING_MAX: Duration = Duration.ofMinutes(270)   // 4h30

    /** Pauza care reseteaza contorul de condus continuu. */
    val BREAK_MIN: Duration = Duration.ofMinutes(45)

    /**
     * Pauza poate fi fractionata in doua parti, dar numai in aceasta ordine:
     * intai cel putin 15 minute, apoi cel putin 30 de minute.
     * Secventa 30 + 15 nu este valida.
     */
    val BREAK_SPLIT_FIRST_MIN: Duration = Duration.ofMinutes(15)
    val BREAK_SPLIT_SECOND_MIN: Duration = Duration.ofMinutes(30)

    // --- Art. 6: limitele de conducere ---

    /** Conducere zilnica, in mod normal. */
    val DAILY_DRIVING_MAX: Duration = Duration.ofHours(9)

    /** Conducere zilnica extinsa, permisa de doua ori pe saptamana calendaristica. */
    val DAILY_DRIVING_EXTENDED: Duration = Duration.ofHours(10)

    /** De cate ori pe saptamana se poate folosi ziua extinsa. */
    const val DAILY_EXTENSIONS_PER_WEEK: Int = 2

    /** Conducere pe saptamana calendaristica. */
    val WEEKLY_DRIVING_MAX: Duration = Duration.ofHours(56)

    /** Conducere pe doua saptamani calendaristice consecutive. */
    val BIWEEKLY_DRIVING_MAX: Duration = Duration.ofHours(90)

    // --- Art. 8: repausul ---

    val DAILY_REST_REGULAR: Duration = Duration.ofHours(11)
    val DAILY_REST_REDUCED: Duration = Duration.ofHours(9)

    /** Cate repausuri zilnice reduse sunt permise intre doua repausuri saptamanale. */
    const val REDUCED_DAILY_RESTS_MAX: Int = 3

    val WEEKLY_REST_REGULAR: Duration = Duration.ofHours(45)
    val WEEKLY_REST_REDUCED: Duration = Duration.ofHours(24)

    // --- Praguri de avertizare (nu provin din regulament) ---

    /** Cu cat timp inainte de limita de condus continuu se avertizeaza. */
    val CONTINUOUS_WARNINGS: List<Duration> =
        listOf(Duration.ofMinutes(30), Duration.ofMinutes(15))

    /** Cu cat timp inainte de limita zilnica se avertizeaza. */
    val DAILY_WARNINGS: List<Duration> =
        listOf(Duration.ofMinutes(60), Duration.ofMinutes(30))
}
