package ro.upt.tahoapp.domain.detection

import ro.upt.tahoapp.domain.model.DriverStatus
import kotlin.math.cos
import kotlin.math.hypot

/**
 * Detectarea condusului **minut cu minut**, ca tahograful.
 *
 * ## De ce inlocuieste automatul cu ferestre de confirmare
 *
 * [SegmentTracker] decidea in timp real: 60 s de miscare sustinuta ca sa
 * porneasca, 5 min de oprire ca sa se opreasca. Comparatia cu tahograful a
 * aratat doua efecte ale ferestrelor:
 *
 * - **orice oprire sub 5 minute era numarata drept condus** — tahograful o
 *   trece imediat pe munca sau repaus;
 * - la pornire, un singur esantion lent intrerupea seria de 60 s, iar inceputul
 *   perioadei se pierdea.
 *
 * Aici fiecare minut se decide separat, cu o intarziere de un minut-doua, pe
 * baza tuturor pozitiilor din el si a deplasarii intre pozitia dinaintea lui si
 * cea de dupa el:
 *
 * - minutul e **in miscare** daca are cel putin o pozitie peste
 *   [speedThresholdKmh] **si** vehiculul s-a deplasat cel putin
 *   [minDisplacementM] — sau daca s-a deplasat peste [strongDisplacementM],
 *   indiferent de viteza raportata;
 * - un minut **fara nicio pozitie**, intre doua minute in miscare, se considera
 *   in miscare: semnalul s-a pierdut, vehiculul nu s-a oprit.
 *
 * Deplasarea elimina zgomotul de noapte: un telefon pe noptiera raporteaza din
 * cand in cand viteze false, dar nu se muta 40 de metri. Pozitiile cu precizie
 * peste [maxAccuracyM] nu participa la decizie.
 *
 * ## Verificarea cu giroscopul
 *
 * GPS-ul poate sari zeci de metri cu telefonul nemiscat, cu viteza falsa si o
 * precizie raportata buna — asa a aparut condusul fals din 22.12.2026, 00:51,
 * acasa. Un telefon intr-un vehicul in mers nu sta insa niciodata perfect pe
 * loc: in camion giroscopul arata 1–4 °/s, la ralanti ~1 °/s, pe motocicleta
 * peste 10 °/s; pe masa, ~0,05 °/s. De aceea, daca giroscopul arata telefonul
 * **nemiscat** un minut intreg (vezi [onRotation]), minutul nu poate fi condus,
 * orice ar spune GPS-ul. Fara date de la giroscop (senzor oprit din setari),
 * decizia ramane numai pe GPS.
 *
 * ## Motocicleta si acasa
 *
 * Doua situatii in care miscarea reala nu e condus pentru tahograf:
 *
 * - **motocicleta** — drumul spre si de la lucru. Pe motocicleta (telefonul in
 *   ghiozdan) rotatia nu scade practic niciodata: a zecea percentila a rotatiei
 *   pe secundele unui minut trece de [MOTO_P10_RAD_S] (~3,4 °/s). In camion, chiar
 *   la viraje, cele mai linistite secunde ale minutului raman sub 0,05 rad/s. Pe
 *   21–27.12.2026: 0 din 1.056 de minute de condus cu camionul clasificate gresit,
 *   281 din 307 minute de motocicleta recunoscute ([isMoto]);
 * - **acasa** — un minut cu o pozitie in raza locului „Acasa” nu e condus
 *   ([onAtHome]); acasa starea e intotdeauna repaus.
 *
 * Starea consemnata urmeaza minutele: primul minut in miscare deschide
 * condusul de la inceputul lui, primul minut oprit il inchide.
 *
 * Clasa nu depinde de Android, deci poate fi testata unitar si reluata pe
 * datele inregistrate — vezi `tools/replay`.
 */
class MinuteTracker(
    initialState: DriverStatus = DriverStatus.REST,
    private val speedThresholdKmh: Double = SPEED_THRESHOLD_KMH,
    private val minDisplacementM: Double = MIN_DISPLACEMENT_M,
    private val strongDisplacementM: Double = STRONG_DISPLACEMENT_M,
    private val maxAccuracyM: Double = MAX_ACCURACY_M,
    private val neighborWindowMs: Long = NEIGHBOR_WINDOW_MS,
    private val graceMs: Long = GRACE_MS,
    private val stillGyroRadS: Double = STILL_GYRO_RAD_S,
    private val motoP10RadS: Double = MOTO_P10_RAD_S
) {

    data class Transition(val newState: DriverStatus, val atMillis: Long)

    private data class Sample(val t: Long, val lat: Double, val lon: Double, val speed: Double)

    var state: DriverStatus = initialState
        private set

    /**
     * Starea in care se trece cand nu se mai detecteaza mers (setarea „Dupa
     * oprire”). Implicit in aplicatie: disponibilitate — la o oprire scurta
     * soferul e de obicei la descarcare sau asteapta, nu in pauza. Acasa ramane
     * oricum repaus (vezi `TrackingService`).
     */
    @Volatile
    var stopStatus: DriverStatus = DriverStatus.REST
        set(value) { field = if (value == DriverStatus.DRIVING) DriverStatus.REST else value }

    /** Pozitiile valide, in ordine cronologica. */
    private val buffer = ArrayDeque<Sample>()

    /** Inceputul urmatorului minut de decis; null pana la prima pozitie. */
    private var nextMinute: Long? = null

    /**
     * Rotatia pe secunda (rad/s), din giroscop. Secundele pot sosi usor in afara
     * ordinii (vin pe alt fir decat pozitiile), deci lista nu e sortata.
     */
    private val rotation = ArrayDeque<Pair<Long, Double>>()

    /** Momentele pozitiilor primite in raza locului „Acasa”. */
    private val atHome = ArrayDeque<Long>()

    /** Inceputul ultimului minut decis ca mers cu motocicleta; null daca nu a fost. */
    var lastMotoMinute: Long? = null
        private set

    /** Inceputul unei curse cu motocicleta, inca nepreluat de [takeMotoStart]. */
    private var pendingMotoStart: Long? = null

    /** Ultimul minut decis era in miscare. */
    private var previousMoving = false

    /** Un minut fara date, amanat pana se stie si minutul urmator. */
    private var heldHole: Long? = null

    /** Adauga o pozitie. Cele imprecise sau in afara ordinii se ignora. */
    fun onSample(timeMillis: Long, lat: Double, lon: Double, speedKmh: Double, accuracyM: Double) {
        if (nextMinute == null) nextMinute = floorMinute(timeMillis) + MINUTE
        if (accuracyM > maxAccuracyM) return
        if (buffer.isNotEmpty() && timeMillis < buffer.last().t) return
        buffer.addLast(Sample(timeMillis, lat, lon, speedKmh))
    }

    /**
     * Adauga rotatia unei secunde: marimea vitezei unghiulare pe cele trei axe
     * (RMS), in rad/s. Optional — fara ea, detectarea foloseste numai GPS-ul.
     */
    fun onRotation(timeMillis: Long, gyroRadS: Double) {
        if (gyroRadS.isNaN()) return
        val decidedUpTo = nextMinute
        if (decidedUpTo != null && timeMillis < decidedUpTo) return
        rotation.addLast(timeMillis to gyroRadS)
        // Fara pozitii, minutele nu se decid si lista nu se goleste; o limitam.
        while (rotation.size > MAX_ROTATION_SECONDS) rotation.removeFirst()
    }

    /** O pozitie primita in raza locului „Acasa”: minutul ei nu poate fi condus. */
    fun onAtHome(timeMillis: Long) {
        val decidedUpTo = nextMinute
        if (decidedUpTo != null && timeMillis < decidedUpTo) return
        atHome.addLast(timeMillis)
        while (atHome.size > MAX_ROTATION_SECONDS) atHome.removeFirst()
    }

    /**
     * Inceputul unei curse noi cu motocicleta (primul minut de motocicleta dupa
     * cel putin [MOTO_BREAK_MS] fara), o singura data; apoi null.
     */
    fun takeMotoStart(): Long? = pendingMotoStart.also { pendingMotoStart = null }

    /**
     * Decide minutele incheiate pana la [nowMillis] si intoarce tranzitiile
     * rezultate, in ordine. Se apeleaza periodic.
     */
    fun onTick(nowMillis: Long): List<Transition> {
        val result = mutableListOf<Transition>()
        while (true) {
            val m = nextMinute ?: break
            val end = m + MINUTE
            if (nowMillis < end + graceMs) break

            val after = buffer.firstOrNull { it.t >= end }
            // Pozitia de dupa minut lipseste inca: asteptam, dar nu la nesfarsit.
            if (after == null && nowMillis < end + neighborWindowMs) break

            val (moving, hasData) = classify(m, end, after)
            val still = isStill(m, end)
            val moto = moving && isMoto(m, end)
            val home = atHome.any { it in m until end }
            if (moto) {
                val last = lastMotoMinute
                if (last == null || m - last > MOTO_BREAK_MS) pendingMotoStart = m
                lastMotoMinute = m
            }
            val blocked = still || moto || home
            decide(m, moving && !blocked, hasData, blocked, result)

            nextMinute = end
            while (buffer.isNotEmpty() && buffer.first().t < end - neighborWindowMs) buffer.removeFirst()
            rotation.removeAll { it.first < end }
            atHome.removeAll { it < end }
        }
        return result
    }

    /** Aliniaza automatul la o stare stiuta din afara — aleasa manual, sau reluata la pornire. */
    fun overrideState(newState: DriverStatus) {
        state = newState
        previousMoving = newState == DriverStatus.DRIVING
        heldHole = null
    }

    // ------------------------------------------------------------------ interne

    private fun classify(start: Long, end: Long, after: Sample?): Pair<Boolean, Boolean> {
        val inside = buffer.filter { it.t in start until end }
        val before = buffer.lastOrNull { it.t < start }

        val displacement =
            if (before != null && after != null && after.t - before.t < neighborWindowMs) distance(before, after)
            else 0.0

        val fast = inside.any { it.speed > speedThresholdKmh }
        val moving = (fast && displacement >= minDisplacementM) || displacement >= strongDisplacementM
        return moving to inside.isNotEmpty()
    }

    /**
     * Telefonul a stat nemiscat tot minutul: cel putin [STILL_MIN_SECONDS] secunde
     * cu giroscop, dintre care cel mult o zecime peste [stillGyroRadS].
     */
    private fun isStill(start: Long, end: Long): Boolean {
        var n = 0
        var active = 0
        for ((t, g) in rotation) {
            if (t < start || t >= end) continue
            n++
            if (g >= stillGyroRadS) active++
        }
        return n >= STILL_MIN_SECONDS && active * 10 <= n
    }

    /**
     * Mers cu motocicleta: cel putin [STILL_MIN_SECONDS] secunde cu giroscop, iar a
     * zecea percentila a rotatiei lor peste [motoP10RadS] — rotatia nu se opreste.
     */
    private fun isMoto(start: Long, end: Long): Boolean {
        val values = rotation.filter { it.first in start until end }.map { it.second }.sorted()
        if (values.size < STILL_MIN_SECONDS) return false
        return values[values.size / 10] >= motoP10RadS
    }

    private fun decide(minute: Long, moving: Boolean, hasData: Boolean, still: Boolean, out: MutableList<Transition>) {
        heldHole?.let { hole ->
            heldHole = null
            apply(hole, previousMoving && moving, out)
        }
        // Un minut fara pozitii se completeaza din vecini, dar nu daca giroscopul il arata nemiscat.
        if (!moving && !hasData && previousMoving && !still) {
            heldHole = minute
            return
        }
        apply(minute, moving, out)
    }

    private fun apply(minute: Long, moving: Boolean, out: MutableList<Transition>) {
        previousMoving = moving
        if (moving && state != DriverStatus.DRIVING) {
            state = DriverStatus.DRIVING
            out += Transition(DriverStatus.DRIVING, minute)
        } else if (!moving && state == DriverStatus.DRIVING) {
            state = stopStatus
            out += Transition(stopStatus, minute)
        }
    }

    private fun distance(a: Sample, b: Sample): Double {
        val y = (b.lat - a.lat) * METERS_PER_DEGREE
        val x = (b.lon - a.lon) * METERS_PER_DEGREE * cos(Math.toRadians((a.lat + b.lat) / 2))
        return hypot(x, y)
    }

    private fun floorMinute(t: Long) = t - Math.floorMod(t, MINUTE)

    companion object {
        const val MINUTE = 60_000L

        // Valorile de mai jos sunt alese prin reluarea pe datele din 07.09-02.10.2026,
        // comparate cu tahograful (tools/replay). Diferentele intre variantele
        // apropiate au fost mici; s-a ales cea care prinde si mersul lent — pe care
        // tahograful il numara condus — fara condus fals noaptea.
        const val SPEED_THRESHOLD_KMH = 3.0
        const val MIN_DISPLACEMENT_M = 40.0
        const val STRONG_DISPLACEMENT_M = 80.0
        const val MAX_ACCURACY_M = 25.0

        /** Cat de departe se cauta pozitia dinaintea si de dupa un minut. */
        const val NEIGHBOR_WINDOW_MS = 180_000L

        /** Cat se asteapta dupa sfarsitul unui minut, pentru pozitia de dupa el. */
        const val GRACE_MS = 15_000L

        /**
         * Sub 0,2 °/s telefonul e nemiscat. Masurat pe 21–27.12.2026: pe masa
         * ~0,05 °/s, in camionul parcat cu motorul oprit ~0,05–0,07 °/s, la ralanti
         * ~1 °/s, in mers 1–4 °/s (camion) si peste 10 °/s (motocicleta). Pe cele
         * 1.155 de minute de condus detectate in acea saptamana, regula a eliminat
         * exact cele 3 minute false (telefonul pe loc, GPS-ul sarind) si niciunul real.
         */
        const val STILL_GYRO_RAD_S = 0.2 * Math.PI / 180

        /** Cate secunde cu giroscop trebuie sa aiba minutul ca sa poata fi declarat nemiscat. */
        const val STILL_MIN_SECONDS = 30

        /** Prag pentru motocicleta: a zecea percentila a rotatiei pe minut, 0,06 rad/s. */
        const val MOTO_P10_RAD_S = 0.06

        /** O pauza de motocicleta mai lunga de atat incepe o cursa noua (si o intrebare noua). */
        const val MOTO_BREAK_MS = 10 * 60_000L

        /** Cel mult 20 de minute de rotatii pastrate in asteptarea deciziei. */
        private const val MAX_ROTATION_SECONDS = 1200

        private const val METERS_PER_DEGREE = 111_320.0
    }
}
