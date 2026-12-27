package ro.upt.tahoapp.domain.sprint

import kotlin.math.sqrt

/**
 * Momentul plecarii de pe loc, din accelerometru.
 *
 * GPS-ul da viteza o data pe secunda, deci singur ar fixa inceputul unei curse
 * 0–100 cu o eroare de pana la o secunda. Accelerometrul vede plecarea in cateva
 * sutimi: vectorul acceleratiei se abate de la cel masurat pe loc (gravitatia,
 * plus inclinarea telefonului) de indata ce vehiculul accelereaza.
 *
 * - **referinta** — media vectorului in ultima secunda dinaintea abaterii;
 * - **semnalul** — media pe ultimele [smoothMs] (vibratiile motorului se anuleaza);
 * - **plecarea** — semnalul se abate de la referinta peste [thresholdMs2] cel
 *   putin [holdMs] fara intrerupere; momentul intors este inceputul abaterii.
 *
 * Clasa nu depinde de Android.
 */
class LaunchDetector(
    private val thresholdMs2: Double = THRESHOLD_MS2,
    private val holdMs: Long = HOLD_MS,
    private val baselineMs: Long = BASELINE_MS,
    private val smoothMs: Long = SMOOTH_MS
) {
    private data class S(val t: Long, val x: Double, val y: Double, val z: Double)

    private val samples = ArrayDeque<S>()
    private var streakStart: Long? = null
    private var frozenBaseline: DoubleArray? = null

    /** Plecarea detectata; ramane setata pana la [reset]. */
    var launchMillis: Long? = null
        private set

    fun reset() {
        samples.clear()
        streakStart = null
        frozenBaseline = null
        launchMillis = null
    }

    /** Adauga o citire; intoarce momentul plecarii la prima detectare, altfel null. */
    fun onAccel(t: Long, x: Double, y: Double, z: Double): Long? {
        if (launchMillis != null) return null
        if (samples.isNotEmpty() && t < samples.last().t) return null
        samples.addLast(S(t, x, y, z))
        while (samples.isNotEmpty() && samples.first().t < t - baselineMs - smoothMs - holdMs) samples.removeFirst()

        if (samples.first().t > t - baselineMs - smoothMs) return null   // inca nu avem o secunda de referinta

        val smooth = mean(t - smoothMs, t + 1) ?: return null
        val base = frozenBaseline ?: mean(t - smoothMs - baselineMs, t - smoothMs) ?: return null
        val dev = dist(smooth, base)

        if (dev > thresholdMs2) {
            val start = streakStart ?: t.also { streakStart = it; frozenBaseline = base }
            if (t - start >= holdMs) {
                // Abaterea mediei pe [smoothMs] incepe, in medie, la jumatatea ferestrei.
                launchMillis = start - smoothMs / 2
                return launchMillis
            }
        } else {
            streakStart = null
            frozenBaseline = null
        }
        return null
    }

    private fun mean(from: Long, until: Long): DoubleArray? {
        var n = 0; var sx = 0.0; var sy = 0.0; var sz = 0.0
        for (s in samples) if (s.t in from until until) { n++; sx += s.x; sy += s.y; sz += s.z }
        return if (n == 0) null else doubleArrayOf(sx / n, sy / n, sz / n)
    }

    private fun dist(a: DoubleArray, b: DoubleArray): Double {
        val dx = a[0] - b[0]; val dy = a[1] - b[1]; val dz = a[2] - b[2]
        return sqrt(dx * dx + dy * dy + dz * dz)
    }

    companion object {
        /** 0,6 m/s²: o plecare normala are 2–4 m/s²; vibratia la ralanti, mediata pe 0,1 s, sub 0,2. */
        const val THRESHOLD_MS2 = 0.6
        const val HOLD_MS = 200L
        const val BASELINE_MS = 1000L
        const val SMOOTH_MS = 100L
    }
}
