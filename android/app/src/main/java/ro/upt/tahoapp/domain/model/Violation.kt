package ro.upt.tahoapp.domain.model

import java.time.Duration
import java.time.Instant

enum class ViolationType {
    CONTINUOUS_DRIVING,
    DAILY_DRIVING,
    WEEKLY_DRIVING,
    BIWEEKLY_DRIVING,
    INSUFFICIENT_DAILY_REST,
    INSUFFICIENT_WEEKLY_REST
}

/**
 * O depasire constatata a unei limite. Se inregistreaza, nu se corecteaza:
 * sistemul consemneaza ce s-a intamplat, nu impiedica soferul sa conduca.
 */
data class Violation(
    val type: ViolationType,
    val occurredAt: Instant,
    val limit: Duration,
    val actual: Duration
) {
    val exceededBy: Duration get() = actual.minus(limit)
}
