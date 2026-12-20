package ro.upt.tahoapp.domain.sensors

import kotlin.math.sqrt

/** Agregatele unei secunde, conform docs/11, sectiunea 2.1. Null = senzor oprit sau fara date. */
data class SensorSecond(
    val timeUtc: Long,
    val accSamples: Int,
    val axRms: Double?, val ayRms: Double?, val azRms: Double?,
    val axVar: Double?, val ayVar: Double?, val azVar: Double?,
    val accMagMean: Double?, val accMagMin: Double?, val accMagMax: Double?,
    val gyroSamples: Int,
    val gxRms: Double?, val gyRms: Double?, val gzRms: Double?
)

/**
 * Reduce esantioanele brute ale accelerometrului si giroscopului — circa 50 pe
 * secunda, pe fiecare axa — la cincisprezece valori pe secunda.
 *
 * Se pastreaza amplitudinea (RMS) si dispersia (varianta) pe fiecare axa,
 * magnitudinea vectorului de acceleratie, independenta de orientarea
 * telefonului, cu minimul si maximul ei — socurile — si numarul de esantioane
 * primite efectiv: Android nu garanteaza frecventa ceruta, iar fara el nu se
 * stie daca o secunda e valida.
 *
 * Clasa nu depinde de Android, deci poate fi testata unitar.
 */
class SensorWindow {

    private class Axis {
        var n = 0; var sum = 0.0; var sumSq = 0.0
        fun add(v: Double) { n++; sum += v; sumSq += v * v }
        fun rms() = if (n == 0) null else sqrt(sumSq / n)
        fun variance() = if (n == 0) null else (sumSq / n - (sum / n) * (sum / n)).coerceAtLeast(0.0)
    }

    private var second: Long? = null
    private var acc = Array(3) { Axis() }
    private var gyro = Array(3) { Axis() }
    private var magN = 0; private var magSum = 0.0
    private var magMin = Double.MAX_VALUE; private var magMax = -Double.MAX_VALUE

    /** Adauga un esantion de acceleratie; intoarce secunda precedenta, daca tocmai s-a incheiat. */
    fun addAccel(timeMillis: Long, x: Double, y: Double, z: Double): SensorSecond? {
        val closed = roll(timeMillis)
        acc[0].add(x); acc[1].add(y); acc[2].add(z)
        val m = sqrt(x * x + y * y + z * z)
        magN++; magSum += m
        if (m < magMin) magMin = m
        if (m > magMax) magMax = m
        return closed
    }

    /** Adauga un esantion de viteza unghiulara. */
    fun addGyro(timeMillis: Long, x: Double, y: Double, z: Double): SensorSecond? {
        val closed = roll(timeMillis)
        gyro[0].add(x); gyro[1].add(y); gyro[2].add(z)
        return closed
    }

    /** Incheie secunda in curs, daca exista; la oprirea colectarii. */
    fun flush(): SensorSecond? = second?.let { s -> build(s).also { reset(null) } }

    private fun roll(timeMillis: Long): SensorSecond? {
        val s = timeMillis - Math.floorMod(timeMillis, 1000L)
        val current = second
        return when {
            current == null -> { second = s; null }
            s > current -> build(current).also { reset(s) }
            else -> null   // acelasi moment sau esantion intarziat: ramane in secunda curenta
        }
    }

    private fun build(s: Long) = SensorSecond(
        timeUtc = s,
        accSamples = acc[0].n,
        axRms = acc[0].rms(), ayRms = acc[1].rms(), azRms = acc[2].rms(),
        axVar = acc[0].variance(), ayVar = acc[1].variance(), azVar = acc[2].variance(),
        accMagMean = if (magN == 0) null else magSum / magN,
        accMagMin = if (magN == 0) null else magMin,
        accMagMax = if (magN == 0) null else magMax,
        gyroSamples = gyro[0].n,
        gxRms = gyro[0].rms(), gyRms = gyro[1].rms(), gzRms = gyro[2].rms()
    )

    private fun reset(next: Long?) {
        second = next
        acc = Array(3) { Axis() }
        gyro = Array(3) { Axis() }
        magN = 0; magSum = 0.0; magMin = Double.MAX_VALUE; magMax = -Double.MAX_VALUE
    }
}
