package ro.upt.tahoapp.domain.notifications

import ro.upt.tahoapp.domain.model.ViolationType
import java.time.Duration

/**
 * O avertizare care trebuie adusa la cunostinta soferului.
 *
 * Modelul nu contine texte: acestea apartin interfetei. Aici se transmit doar
 * faptul si datele lui, ca stratul de domeniu sa ramana independent de limba
 * si de platforma.
 *
 * [key] este identitatea avertizarii, folosita pentru a nu o repeta. Doua
 * evaluari succesive care produc aceeasi cheie descriu aceeasi avertizare.
 */
sealed interface DriverWarning {

    val key: String

    /** Se apropie limita de condus continuu (CF13). */
    data class ContinuousDrivingApproaching(
        val thresholdMinutes: Long,
        val remaining: Duration
    ) : DriverWarning {
        override val key: String get() = "continuu-$thresholdMinutes"
    }

    /** Limita de condus continuu a fost atinsa: pauza este obligatorie. */
    data object ContinuousDrivingDue : DriverWarning {
        override val key: String get() = "continuu-atins"
    }

    /** Se apropie limita zilnica de conducere (CF14). */
    data class DailyDrivingApproaching(
        val thresholdMinutes: Long,
        val remaining: Duration
    ) : DriverWarning {
        override val key: String get() = "zilnic-$thresholdMinutes"
    }

    data object DailyDrivingDue : DriverWarning {
        override val key: String get() = "zilnic-atins"
    }

    /** Pauza obligatorie a fost indeplinita (CF15). */
    data class BreakCompleted(val since: Long) : DriverWarning {
        override val key: String get() = "pauza-completa-$since"
    }

    /** O limita a fost depasita (CF16). */
    data class LimitExceeded(
        val type: ViolationType,
        val exceededBy: Duration,
        val occurredAtMillis: Long
    ) : DriverWarning {
        override val key: String get() = "incalcare-${type.name}-$occurredAtMillis"
    }
}
