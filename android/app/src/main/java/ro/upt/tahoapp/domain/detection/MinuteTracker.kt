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
    private val graceMs: Long = GRACE_MS
) {

    data class Transition(val newState: DriverStatus, val atMillis: Long)

    private data class Sample(val t: Long, val lat: Double, val lon: Double, val speed: Double)

    var state: DriverStatus = initialState
        private set

    /** Pozitiile valide, in ordine cronologica. */
    private val buffer = ArrayDeque<Sample>()

    /** Inceputul urmatorului minut de decis; null pana la prima pozitie. */
    private var nextMinute: Long? = null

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
            decide(m, moving, hasData, result)

            nextMinute = end
            while (buffer.isNotEmpty() && buffer.first().t < end - neighborWindowMs) buffer.removeFirst()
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

    private fun decide(minute: Long, moving: Boolean, hasData: Boolean, out: MutableList<Transition>) {
        heldHole?.let { hole ->
            heldHole = null
            apply(hole, previousMoving && moving, out)
        }
        if (!moving && !hasData && previousMoving) {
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
            state = DriverStatus.REST
            out += Transition(DriverStatus.REST, minute)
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

        private const val METERS_PER_DEGREE = 111_320.0
    }
}
