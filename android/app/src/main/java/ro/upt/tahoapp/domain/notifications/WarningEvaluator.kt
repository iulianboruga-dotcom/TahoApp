package ro.upt.tahoapp.domain.notifications

import ro.upt.tahoapp.domain.model.ComplianceState
import ro.upt.tahoapp.domain.model.DriverStatus
import ro.upt.tahoapp.domain.rules.RegulationLimits
import java.time.Duration

/**
 * Stabileste ce avertizari sunt valabile la un moment dat.
 *
 * Functia este **fara stare** si intoarce conditiile adevarate *acum*, nu
 * schimbarile. Detectarea momentului in care o avertizare devine noua se face
 * in afara, comparand multimea curenta cu cea anterioara.
 *
 * Aceasta separare are un motiv practic: o avertizare emisa o singura data, la
 * momentul trecerii pragului, s-ar pierde daca aplicatia e oprita chiar atunci.
 * Evaluand conditia, nu tranzitia, avertizarea reapare la urmatoarea evaluare.
 */
object WarningEvaluator {

    fun evaluate(state: ComplianceState): List<DriverWarning> {
        val warnings = mutableListOf<DriverWarning>()

        // --- condus continuu (CF13) ---
        if (state.currentStatus == DriverStatus.DRIVING) {
            if (state.remainingContinuous.isZero) {
                warnings += DriverWarning.ContinuousDrivingDue
            } else {
                RegulationLimits.CONTINUOUS_WARNINGS.forEach { threshold ->
                    if (state.remainingContinuous <= threshold) {
                        warnings += DriverWarning.ContinuousDrivingApproaching(
                            thresholdMinutes = threshold.toMinutes(),
                            remaining = state.remainingContinuous
                        )
                    }
                }
            }

            // --- limita zilnica (CF14) ---
            if (state.remainingDaily.isZero) {
                warnings += DriverWarning.DailyDrivingDue
            } else {
                RegulationLimits.DAILY_WARNINGS.forEach { threshold ->
                    if (state.remainingDaily <= threshold) {
                        warnings += DriverWarning.DailyDrivingApproaching(
                            thresholdMinutes = threshold.toMinutes(),
                            remaining = state.remainingDaily
                        )
                    }
                }
            }
        }

        // --- pauza indeplinita (CF15) ---
        if (state.currentStatus == DriverStatus.REST || state.currentStatus == DriverStatus.AVAILABILITY) {
            val resting = Duration.between(state.currentStatusSince, state.evaluatedAt)
            if (resting >= RegulationLimits.BREAK_MIN) {
                warnings += DriverWarning.BreakCompleted(
                    since = state.currentStatusSince.toEpochMilli()
                )
            }
        }

        // --- depasiri (CF16) ---
        state.violations.forEach { violation ->
            warnings += DriverWarning.LimitExceeded(
                type = violation.type,
                exceededBy = violation.exceededBy,
                occurredAtMillis = violation.occurredAt.toEpochMilli()
            )
        }

        return warnings
    }
}
