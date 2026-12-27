package ro.upt.tahoapp.domain.sprint

/**
 * Cronometrul de acceleratie si franare, din viteza GPS (Doppler).
 *
 * **Acceleratie** — se armeaza cu vehiculul pe loc. Cursa incepe la plecare:
 * momentul dat de [LaunchDetector] daca exista, altfel extrapolat din primele
 * doua viteze. Timpii de trecere prin 30, 50, 60, 80, 100 km/h si prin 100, 201,
 * 402 m se interpoleaza intre citirile GPS, deci nu depind de faptul ca o
 * citire cade exact pe prag. Cursa se incheie cand s-au atins 100 km/h si 402 m,
 * cand viteza scade cu [LIFT_KMH] sub maximul cursei (s-a luat piciorul de pe
 * acceleratie) sau dupa [MAX_RUN_MS].
 *
 * **Franare** — se armeaza oricand. Dupa ce viteza a trecut de 100 km/h,
 * cronometrul porneste in momentul in care coboara sub 100 si se opreste la
 * oprirea completa; se masoara timpul si distanta. Daca viteza creste din nou
 * peste 100 + [LIFT_KMH], masuratoarea se reia.
 *
 * Distanta se integreaza din viteza (trapez). Clasa nu depinde de Android.
 */
class SprintTimer(val mode: SprintMode) {

    sealed interface State {
        /** Acceleratie: vehiculul trebuie oprit inainte de start. */
        data object WaitingForStop : State
        /** Acceleratie: pe loc, se asteapta plecarea. Franare: se asteapta 100 km/h. */
        data object Ready : State
        /** Franare: peste 100 km/h, se asteapta franarea. */
        data object Above : State
        data class Running(val elapsedS: Double, val speedKmh: Double, val distanceM: Double) : State
        data class Finished(val result: SprintResult) : State
        data class Failed(val reason: String) : State
    }

    var state: State = if (mode == SprintMode.ACCELERATION) State.WaitingForStop else State.Ready
        private set

    private var launch: Long? = null
    private var lastStillT = 0L
    private var firstMoving: Pair<Long, Double>? = null
    private var t0 = 0L
    private var prevT = 0L
    private var prevV = 0.0
    private var prevPrevT = 0L
    private var prevPrevV = 0.0
    private var hasPrev = false
    private var distance = 0.0
    private var maxSpeed = 0.0
    private var minSpeed = 0.0
    private var fixes = 0
    private var fromSensor = false
    private val speedMarks = sortedMapOf<Int, Double>()
    private val distanceMarks = sortedMapOf<Int, Pair<Double, Double>>()

    /**
     * Plecarea vazuta de accelerometru; conteaza numai cat timp vehiculul e pe loc.
     * O detectare mai noua o inlocuieste pe cea veche (telefonul atins inainte de start).
     */
    fun onLaunch(t: Long) {
        if (mode == SprintMode.ACCELERATION && state == State.Ready) launch = t
    }

    /**
     * O citire GPS: momentul (ms), viteza (km/h) si precizia pozitiei (m).
     * Citirile in afara ordinii sau mai imprecise de [MAX_ACCURACY_M] se ignora.
     */
    fun onSpeed(t: Long, kmh: Double, accuracyM: Double = 0.0) {
        if (hasPrev && t <= prevT) return
        if (accuracyM > MAX_ACCURACY_M) return
        val v = kmh.coerceAtLeast(0.0)
        when (mode) {
            SprintMode.ACCELERATION -> acceleration(t, v)
            SprintMode.BRAKING -> braking(t, v)
        }
        prevPrevT = prevT; prevPrevV = prevV
        prevT = t; prevV = v; hasPrev = true
    }

    // ------------------------------------------------------------------ acceleratie

    private fun acceleration(t: Long, v: Double) {
        when (val s = state) {
            State.WaitingForStop -> if (v < STILL_KMH) { state = State.Ready; launch = null; lastStillT = t; firstMoving = null }
            State.Ready -> {
                if (v < STILL_KMH) { lastStillT = t; firstMoving = null; return }
                if (!hasPrev) return
                val l = launch
                if (l != null && l <= t && t - l <= MAX_LAUNCH_LEAD_MS && l >= lastStillT - MAX_LAUNCH_LEAD_MS) {
                    fromSensor = true
                    begin(l)
                    advance(t0, 0.0, t, v)
                    return
                }
                // Fara accelerometru: asteptam a doua viteza in mers si mergem inapoi pe dreapta
                // prin ele pana la 0 km/h — acceleratie constanta la inceputul cursei.
                val first = firstMoving
                if (first == null) { firstMoving = t to v; return }
                val (t1, v1) = first
                val slope = (v - v1) / (t - t1)
                val start = if (slope > 0) (t1 - v1 / slope).toLong() else lastStillT
                // Sub 3 km/h vehiculul poate porni deja; ultima citire „pe loc” nu e o limita stricta.
                begin(start.coerceIn(lastStillT - STILL_SLACK_MS, t1))
                advance(t0, 0.0, t1, v1)
                advance(t1, v1, t, v)
            }
            is State.Running -> {
                advance(prevT, prevV, t, v)
                if (state is State.Running) checkAccelerationEnd(t, v)
            }
            else -> Unit
        }
    }

    private fun begin(start: Long) {
        t0 = start
        distance = 0.0; maxSpeed = 0.0; fixes = 0
        speedMarks.clear(); distanceMarks.clear()
    }

    private fun advance(ta: Long, va: Double, tb: Long, vb: Double) {
        val dt = (tb - ta) / 1000.0
        if (dt <= 0) return
        if (implausible(va, vb, dt)) { state = State.Failed(JUMP); return }
        fixes++
        val d0 = distance
        distance += (va + vb) / 2 / 3.6 * dt
        maxSpeed = maxOf(maxSpeed, vb)
        for (mark in SPEED_MARKS_KMH) {
            if (mark !in speedMarks && va < mark && vb >= mark) {
                val tc = ta + (mark - va) / (vb - va) * (tb - ta)
                speedMarks[mark] = (tc - t0) / 1000.0
            }
        }
        for (mark in DISTANCE_MARKS_M) {
            if (mark !in distanceMarks && d0 < mark && distance >= mark) {
                val f = (mark - d0) / (distance - d0)
                val tc = ta + f * (tb - ta)
                distanceMarks[mark] = (tc - t0) / 1000.0 to (va + f * (vb - va))
            }
        }
        state = State.Running((tb - t0) / 1000.0, vb, distance)
    }

    private fun checkAccelerationEnd(t: Long, v: Double) {
        val complete = SPEED_MARKS_KMH.all { it in speedMarks } && DISTANCE_MARKS_M.all { it in distanceMarks }
        val lifted = v < maxSpeed - LIFT_KMH
        val tooLong = t - t0 > MAX_RUN_MS
        val gap = t - prevT > MAX_GAP_MS
        if (!(complete || lifted || tooLong || gap)) return
        state = if (speedMarks.isEmpty() && distanceMarks.isEmpty()) {
            State.Failed("Cursa prea scurta: nici 30 km/h, nici 100 m")
        } else {
            State.Finished(result(null, null))
        }
    }

    // ------------------------------------------------------------------ franare

    private fun braking(t: Long, v: Double) {
        when (state) {
            State.Ready -> if (v >= BRAKE_FROM_KMH) state = State.Above
            State.Above -> {
                if (v >= BRAKE_FROM_KMH || !hasPrev) return
                if (implausible(prevV, v, (t - prevT) / 1000.0)) return
                // Momentul trecerii sub 100 km/h, intre citirea trecuta si cea curenta.
                val tc = prevT + (prevV - BRAKE_FROM_KMH) / (prevV - v) * (t - prevT)
                t0 = tc.toLong()
                distance = (BRAKE_FROM_KMH + v) / 2 / 3.6 * ((t - t0) / 1000.0)
                maxSpeed = prevV; fixes = 1; minSpeed = v
                state = State.Running((t - t0) / 1000.0, v, distance)
                if (v <= STOP_KMH) finishBraking(t, v)
            }
            is State.Running -> {
                if (v > BRAKE_FROM_KMH + LIFT_KMH) { state = State.Above; return }
                if (t - prevT > MAX_GAP_MS) { state = State.Failed("Semnal GPS pierdut in timpul franarii"); return }
                if (implausible(prevV, v, (t - prevT) / 1000.0)) { state = State.Failed(JUMP); return }
                // Nu s-a franat pana la oprire: viteza a crescut din nou, sau dureaza prea mult.
                if (v > minSpeed + REACCEL_KMH || t - t0 > MAX_BRAKE_MS) {
                    state = if (v >= BRAKE_FROM_KMH) State.Above else State.Ready
                    return
                }
                minSpeed = minOf(minSpeed, v)
                fixes++
                if (v <= STOP_KMH) { finishBraking(t, v); return }
                distance += (prevV + v) / 2 / 3.6 * ((t - prevT) / 1000.0)
                state = State.Running((t - t0) / 1000.0, v, distance)
            }
            else -> Unit
        }
    }

    /**
     * Oprirea a avut loc intre citirea trecuta si cea curenta. Se estimeaza cu
     * deceleratia dintre ultimele doua citiri in mers, nu cu momentul citirii
     * de 0 km/h, care poate veni pana la o secunda mai tarziu.
     */
    private fun finishBraking(t: Long, v: Double) {
        val decel = if (prevPrevT in 1 until prevT && prevPrevV > prevV) (prevPrevV - prevV) / (prevT - prevPrevT) else 0.0
        var stopT = t.toDouble()
        if (decel > 0 && prevV > v) stopT = minOf(t.toDouble(), prevT + prevV / decel)
        val startOfSegment = maxOf(prevT, t0)
        val vStart = if (startOfSegment == t0) BRAKE_FROM_KMH else prevV
        val seg = (stopT - startOfSegment) / 1000.0
        if (state is State.Running && startOfSegment == prevT) distance += vStart / 2 / 3.6 * seg
        else distance = BRAKE_FROM_KMH / 2 / 3.6 * ((stopT - t0) / 1000.0)
        state = State.Finished(result((stopT - t0) / 1000.0, distance))
    }

    /** O schimbare de viteza peste [MAX_ACCEL_MS2] e un salt de pozitie GPS, nu miscare reala. */
    private fun implausible(va: Double, vb: Double, dt: Double): Boolean =
        dt > 0 && kotlin.math.abs(vb - va) / 3.6 / dt > MAX_ACCEL_MS2

    private fun result(brakeS: Double?, brakeM: Double?): SprintResult {
        val durationS = (prevT.coerceAtLeast(t0) - t0) / 1000.0
        return SprintResult(
            mode = mode,
            startMillis = t0,
            speedMarks = speedMarks.map { (k, s) -> SpeedMark(k, s) },
            distanceMarks = distanceMarks.map { (m, p) -> DistanceMark(m, p.first, p.second) },
            brakeSeconds = brakeS,
            brakeDistanceM = brakeM,
            maxSpeedKmh = maxSpeed,
            launchFromSensor = fromSensor,
            gpsHz = if (durationS > 0) fixes / durationS else 0.0
        )
    }

    companion object {
        val SPEED_MARKS_KMH = listOf(30, 50, 60, 80, 100)
        val DISTANCE_MARKS_M = listOf(100, 201, 402)
        const val BRAKE_FROM_KMH = 100.0

        /** Sub 3 km/h vehiculul e considerat pe loc (zgomotul GPS in stationare e 0–2 km/h). */
        const val STILL_KMH = 3.0
        const val STOP_KMH = 1.0
        const val STILL_SLACK_MS = 1_500L
        /** ~1,5 g: peste orice acceleratie sau franare a unui vehicul de strada. */
        const val MAX_ACCEL_MS2 = 15.0
        const val MAX_ACCURACY_M = 20.0
        /** O franare care nu ajunge la oprire in 20 s nu e o masuratoare 100-0. */
        const val MAX_BRAKE_MS = 20_000L
        const val REACCEL_KMH = 5.0
        private const val JUMP = "Salt de pozitie GPS, masuratoare anulata"
        const val LIFT_KMH = 10.0
        const val MAX_RUN_MS = 120_000L
        const val MAX_GAP_MS = 3_000L
        /** Plecarea din accelerometru e luata in seama daca precede prima viteza in mers cu cel mult atat. */
        const val MAX_LAUNCH_LEAD_MS = 5_000L
    }
}

enum class SprintMode { ACCELERATION, BRAKING }

data class SpeedMark(val kmh: Int, val seconds: Double)
data class DistanceMark(val meters: Int, val seconds: Double, val speedKmh: Double)

data class SprintResult(
    val mode: SprintMode,
    val startMillis: Long,
    val speedMarks: List<SpeedMark>,
    val distanceMarks: List<DistanceMark>,
    val brakeSeconds: Double?,
    val brakeDistanceM: Double?,
    val maxSpeedKmh: Double,
    val launchFromSensor: Boolean,
    val gpsHz: Double
) {
    fun timeTo(kmh: Int): Double? = speedMarks.firstOrNull { it.kmh == kmh }?.seconds
    fun distance(m: Int): DistanceMark? = distanceMarks.firstOrNull { it.meters == m }
}
