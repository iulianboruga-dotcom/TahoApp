package ro.upt.tahoapp.domain.detection

import ro.upt.tahoapp.domain.model.DriverStatus

/**
 * Automatul de stari care decide cand incepe si cand se termina o perioada de condus.
 *
 * Logica, pe scurt:
 *  - trecerea REST -> DRIVING cere viteza peste prag mentinuta [startConfirmMs];
 *  - trecerea DRIVING -> REST cere viteza sub prag mentinuta [stopConfirmMs];
 *  - **anularea unei opriri in curs cere tot [startConfirmMs] de miscare sustinuta**,
 *    nu un singur esantion.
 *
 * Ultima regula este esentiala. Masuratorile pe zece zile de functionare au aratat
 * ca 3,5% dintre pozitiile inregistrate in stationare raporteaza viteze peste prag —
 * un varf fals la fiecare 5-6 minute, comparabil cu fereastra de oprire insasi.
 * Daca un singur esantion anuleaza fereastra, aceasta nu apuca niciodata sa se
 * inchida, iar o perioada de condus ramane deschisa la nesfarsit. Doua treimi dintre
 * aceste varfuri sunt puncte izolate, deci cerinta de persistenta le elimina pe toate,
 * fara sa piarda vreo deplasare reala.
 *
 * Automatul raporteaza numai [DriverStatus.DRIVING] si [DriverStatus.REST]: senzorii
 * nu pot deosebi munca de disponibilitate. Acele doua stari se consemneaza manual
 * de catre sofer (CF4).
 *
 * Momentul raportat al tranzitiei NU este momentul confirmarii, ci momentul in care
 * a inceput conditia — astfel perioadele nu pierd timpul de confirmare.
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

    /** De cand se mentine miscarea, in starile de repaus. */
    private var movingSince: Long? = null

    /** De cand se mentine oprirea, in starea de condus. */
    private var stoppedSince: Long? = null

    /**
     * De cand a reaparut miscarea in timpul unei opriri in curs.
     *
     * Fereastra de oprire se anuleaza numai daca aceasta miscare se mentine
     * [startConfirmMs]. Un varf izolat de zgomot o lasa neatinsa.
     */
    private var resumingSince: Long? = null

    /** Ultimul moment la care automatul a primit informatie. */
    private var lastSeen: Long? = null

    // ------------------------------------------------------------------ intrari

    /**
     * Se apeleaza pentru fiecare pozitie primita.
     * Intoarce o tranzitie daca starea s-a schimbat, altfel null.
     */
    fun onSample(timeMillis: Long, speedKmh: Double): Transition? {
        lastSeen = timeMillis
        val moving = speedKmh > movingThresholdKmh

        return when (state) {
            DriverStatus.DRIVING -> onSampleWhileDriving(timeMillis, moving)
            else -> onSampleWhileStopped(timeMillis, moving)
        }
    }

    /**
     * Se apeleaza periodic, independent de sosirea pozitiilor.
     *
     * Fara aceasta, conditia de oprire se evalueaza doar cand vine un esantion nou.
     * Daca semnalul se pierde — au fost masurate 14 intreruperi insumand cinci ore —
     * nu se evalueaza nimic, iar perioada ramane deschisa desi vehiculul stationeaza
     * de mult.
     *
     * Nu inventeaza date: doar verifica daca ferestrele deja deschise au expirat.
     */
    fun onTick(timeMillis: Long): Transition? {
        if (state != DriverStatus.DRIVING) return null

        val since = stoppedSince ?: return null
        if (timeMillis - since < stopConfirmMs) return null

        state = DriverStatus.REST
        clearTimers()
        return Transition(DriverStatus.REST, since)
    }

    /**
     * Aliniaza automatul la o stare cunoscuta din afara: aleasa manual de sofer,
     * sau reluata din jurnal la pornirea serviciului.
     *
     * Fara aceasta sincronizare la pornire, automatul porneste din repaus in timp ce
     * jurnalul spune ca soferul conduce. Din acel moment cele doua nu mai sunt de
     * acord, iar tranzitiile nu se mai emit deloc.
     */
    fun overrideState(newState: DriverStatus) {
        state = newState
        clearTimers()
    }

    // ------------------------------------------------------------------- interne

    private fun onSampleWhileDriving(timeMillis: Long, moving: Boolean): Transition? {
        if (moving) {
            // Miscarea reaparuta anuleaza oprirea numai daca se mentine.
            val resumed = resumingSince ?: timeMillis.also { resumingSince = it }
            if (timeMillis - resumed >= startConfirmMs) {
                stoppedSince = null
                resumingSince = null
            }
            return null
        }

        // Un esantion sub prag intrerupe seria de miscare, dar nu si fereastra de oprire.
        resumingSince = null
        val since = stoppedSince ?: timeMillis.also { stoppedSince = it }

        if (timeMillis - since >= stopConfirmMs) {
            state = DriverStatus.REST
            clearTimers()
            return Transition(DriverStatus.REST, since)
        }
        return null
    }

    private fun onSampleWhileStopped(timeMillis: Long, moving: Boolean): Transition? {
        if (!moving) {
            movingSince = null
            return null
        }

        val since = movingSince ?: timeMillis.also { movingSince = it }
        if (timeMillis - since < startConfirmMs) return null

        state = DriverStatus.DRIVING
        clearTimers()
        return Transition(DriverStatus.DRIVING, since)
    }

    private fun clearTimers() {
        movingSince = null
        stoppedSince = null
        resumingSince = null
    }

    companion object {
        /** Sub aceasta viteza vehiculul se considera oprit (zgomotul GPS da 1-3 km/h in stationare). */
        const val MOVING_THRESHOLD_KMH = 5.0

        /** Cat trebuie mentinuta miscarea pentru a confirma inceputul — sau reluarea — condusului. */
        const val START_CONFIRM_MS = 60_000L

        /** Cat trebuie mentinuta oprirea pentru a incheia perioada de condus. */
        const val STOP_CONFIRM_MS = 5 * 60_000L
    }
}
