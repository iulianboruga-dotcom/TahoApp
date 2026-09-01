package ro.upt.tahoapp.domain.detection

import ro.upt.tahoapp.domain.model.DriverStatus

/**
 * Automatul de stari care decide cand incepe si cand se termina o perioada de condus.
 *
 * Logica, pe scurt:
 *  - trecerea REST -> DRIVING cere viteza peste prag mentinuta [startConfirmMs]
 *    (evita sesiunile false generate de manevre in parcare);
 *  - trecerea DRIVING -> REST cere viteza sub prag mentinuta [stopConfirmMs]
 *    (evita fragmentarea sesiunii la semafoare si in trafic).
 *
 * Momentul tranzitiei raportat NU este momentul confirmarii, ci momentul in care
 * a inceput conditia - astfel perioadele nu pierd timpul de confirmare.
 *
 * Automatul raporteaza numai [DriverStatus.DRIVING] si [DriverStatus.REST]:
 * senzorii nu pot deosebi munca de disponibilitate. Acele doua stari se
 * consemneaza manual de catre sofer (CF4).
 *
 * Clasa nu depinde de Android, deci poate fi testata unitar.
 */
class SegmentTracker(
    private val movingThresholdKmh: Double = MOVING_THRESHOLD_KMH,
    private val startConfirmMs: Long = START_CONFIRM_MS,
    private val stopConfirmMs: Long = STOP_CONFIRM_MS,
    initialState: DriverStatus = DriverStatus.REST
) {

    data class Transition(val newState: DriverStatus, val atMillis: Long)

    var state: DriverStatus = initialState
        private set

    private var movingSince: Long? = null
    private var stoppedSince: Long? = null

    /**
     * Se apeleaza pentru fiecare pozitie primita de la Location API.
     * Intoarce o tranzitie daca starea s-a schimbat, altfel null.
     */
    fun onSample(timeMillis: Long, speedKmh: Double): Transition? {
        val moving = speedKmh > movingThresholdKmh

        return when (state) {
            DriverStatus.REST -> {
                if (moving) {
                    val since = movingSince ?: timeMillis.also { movingSince = it }
                    if (timeMillis - since >= startConfirmMs) {
                        state = DriverStatus.DRIVING
                        movingSince = null
                        stoppedSince = null
                        Transition(DriverStatus.DRIVING, since)
                    } else null
                } else {
                    movingSince = null
                    null
                }
            }

            DriverStatus.DRIVING -> {
                if (!moving) {
                    val since = stoppedSince ?: timeMillis.also { stoppedSince = it }
                    if (timeMillis - since >= stopConfirmMs) {
                        state = DriverStatus.REST
                        stoppedSince = null
                        movingSince = null
                        Transition(DriverStatus.REST, since)
                    } else null
                } else {
                    stoppedSince = null
                    null
                }
            }

            // Munca si disponibilitatea se consemneaza manual de catre sofer.
            // Cat timp una dintre ele este starea curenta, automatul asteapta:
            // daca vehiculul porneste, tranzitia catre condus se produce prin
            // ramura obisnuita, dupa ce starea revine la repaus.
            DriverStatus.WORK, DriverStatus.AVAILABILITY -> {
                if (moving) {
                    val since = movingSince ?: timeMillis.also { movingSince = it }
                    if (timeMillis - since >= startConfirmMs) {
                        state = DriverStatus.DRIVING
                        movingSince = null
                        stoppedSince = null
                        Transition(DriverStatus.DRIVING, since)
                    } else null
                } else {
                    movingSince = null
                    null
                }
            }
        }
    }

    /**
     * Aliniaza automatul la o stare aleasa manual de sofer.
     *
     * Fara aceasta sincronizare, automatul ar continua sa creada ca soferul
     * conduce si ar emite o tranzitie catre repaus peste cinci minute,
     * anuland alegerea utilizatorului.
     */
    fun overrideState(newState: DriverStatus) {
        state = newState
        movingSince = null
        stoppedSince = null
    }

    companion object {
        /** Sub aceasta viteza vehiculul se considera oprit (zgomotul GPS da 1-3 km/h in stationare). */
        const val MOVING_THRESHOLD_KMH = 5.0

        /** Cat trebuie mentinuta miscarea pentru a confirma inceputul condusului. */
        const val START_CONFIRM_MS = 60_000L

        /** Cat trebuie mentinuta oprirea pentru a incheia perioada de condus. */
        const val STOP_CONFIRM_MS = 5 * 60_000L
    }
}
