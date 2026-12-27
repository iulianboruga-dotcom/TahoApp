package ro.upt.tahoapp.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ro.upt.tahoapp.domain.sprint.SprintMode
import ro.upt.tahoapp.domain.sprint.SprintResult
import ro.upt.tahoapp.domain.sprint.SprintTimer

/** Curse sintetice cu acceleratie constanta; GPS la 1 Hz, decalat fata de plecare. */
class SprintTimerTest {

    private val t0 = 1_800_000_000_000L

    /** Pe loc 5 s, apoi acceleratie [a] m/s² de la [startAt] ms, citiri la fiecare [stepMs] incepand cu [phase]. */
    private fun accelRun(tr: SprintTimer, a: Double, startAt: Long = 5_300, stepMs: Long = 1000, phase: Long = 0,
                         maxKmh: Double = 200.0, untilMs: Long = 60_000) {
        var t = phase
        while (t <= untilMs && tr.state !is SprintTimer.State.Finished) {
            val v = if (t < startAt) 0.0 else minOf(a * (t - startAt) / 1000.0 * 3.6, maxKmh)
            tr.onSpeed(t0 + t, v)
            t += stepMs
        }
    }

    private fun finished(tr: SprintTimer): SprintResult = (tr.state as SprintTimer.State.Finished).result

    @Test
    fun `0-100 cu acceleratie constanta, fara accelerometru`() {
        val tr = SprintTimer(SprintMode.ACCELERATION)
        accelRun(tr, a = 4.0)                    // 0-100 = 27,78/4 = 6,94 s
        val r = finished(tr)
        assertEquals(6.94, r.timeTo(100)!!, 0.05)
        assertEquals(4.17, r.timeTo(60)!!, 0.05)
        assertTrue(!r.launchFromSensor)
    }

    @Test
    fun `distantele si viteza la capatul lor`() {
        val tr = SprintTimer(SprintMode.ACCELERATION)
        accelRun(tr, a = 4.0)
        val r = finished(tr)
        // s = a t² / 2: 100 m in 7,07 s, la 101,8 km/h
        assertEquals(7.07, r.distance(100)!!.seconds, 0.1)
        assertEquals(101.8, r.distance(100)!!.speedKmh, 1.5)
        assertEquals(14.18, r.distance(402)!!.seconds, 0.15)
    }

    @Test
    fun `plecarea din accelerometru fixeaza inceputul`() {
        val tr = SprintTimer(SprintMode.ACCELERATION)
        var t = 0L
        while (t < 5_000) { tr.onSpeed(t0 + t, 0.0); t += 1000 }
        tr.onLaunch(t0 + 5_300)
        accelRun(tr, a = 4.0, startAt = 5_300, phase = 5_000)
        val r = finished(tr)
        assertTrue(r.launchFromSensor)
        assertEquals(t0 + 5_300, r.startMillis)
        assertEquals(6.94, r.timeTo(100)!!, 0.03)
    }

    @Test
    fun `rezultatul nu depinde de faza citirilor GPS`() {
        val a = SprintTimer(SprintMode.ACCELERATION).also { accelRun(it, 3.0, phase = 0) }
        val b = SprintTimer(SprintMode.ACCELERATION).also { accelRun(it, 3.0, phase = 450) }
        assertEquals(finished(a).timeTo(100)!!, finished(b).timeTo(100)!!, 0.1)
    }

    @Test
    fun `trebuie oprit inainte de start`() {
        val tr = SprintTimer(SprintMode.ACCELERATION)
        tr.onSpeed(t0, 40.0)
        tr.onSpeed(t0 + 1000, 45.0)
        assertEquals(SprintTimer.State.WaitingForStop, tr.state)
        tr.onSpeed(t0 + 2000, 0.0)
        assertEquals(SprintTimer.State.Ready, tr.state)
    }

    @Test
    fun `luat piciorul de pe acceleratie la 70 incheie cursa cu ce s-a atins`() {
        val tr = SprintTimer(SprintMode.ACCELERATION)
        var t = 0L
        val speeds = listOf(0.0, 0.0, 0.0, 15.0, 30.0, 45.0, 60.0, 70.0, 65.0, 55.0)
        for (v in speeds) { tr.onSpeed(t0 + t, v); t += 1000 }
        val r = finished(tr)
        assertNotNull(r.timeTo(60))
        assertNull(r.timeTo(100))
        assertEquals(70.0, r.maxSpeedKmh, 0.01)
    }

    @Test
    fun `franare 100-0 cu deceleratie constanta`() {
        val tr = SprintTimer(SprintMode.BRAKING)
        // 120 km/h constant, apoi franare 8 m/s² de la t=10,4 s: 100->0 in 3,47 s, v²/2a = 48,2 m
        var t = 0L
        val brakeAt = 10_400L
        val v120 = 120.0
        val tAt100 = brakeAt + ((v120 - 100) / 3.6 / 8.0 * 1000).toLong()
        while (tr.state !is SprintTimer.State.Finished && t < 30_000) {
            val v = if (t < brakeAt) v120 else maxOf(0.0, v120 - 8.0 * (t - brakeAt) / 1000.0 * 3.6)
            tr.onSpeed(t0 + t, v)
            t += 1000
        }
        val r = finished(tr)
        assertEquals(3.47, r.brakeSeconds!!, 0.1)
        assertEquals(48.2, r.brakeDistanceM!!, 1.5)
        assertEquals((t0 + tAt100).toDouble(), r.startMillis.toDouble(), 30.0)
    }

    @Test
    fun `franarea usoara pana la 80 si reaccelerarea reiau asteptarea`() {
        val tr = SprintTimer(SprintMode.BRAKING)
        var t = 0L
        for (v in listOf(105.0, 110.0, 95.0, 85.0, 100.0, 115.0)) { tr.onSpeed(t0 + t, v); t += 1000 }
        assertEquals(SprintTimer.State.Above, tr.state)
    }

    @Test
    fun `un salt de pozitie GPS anuleaza cursa`() {
        val tr = SprintTimer(SprintMode.ACCELERATION)
        var t = 0L
        for (v in listOf(0.0, 0.0, 0.0, 10.0, 120.0)) { tr.onSpeed(t0 + t, v); t += 1000 }
        assertTrue(tr.state is SprintTimer.State.Failed)
    }

    @Test
    fun `pozitiile imprecise nu participa`() {
        val tr = SprintTimer(SprintMode.ACCELERATION)
        tr.onSpeed(t0, 0.0, 5.0)
        tr.onSpeed(t0 + 1000, 0.0, 5.0)
        tr.onSpeed(t0 + 2000, 40.0, 45.0)      // precizie 45 m: ignorata
        assertEquals(SprintTimer.State.Ready, tr.state)
    }

    @Test
    fun `incetinire fara oprire nu e franare 100-0`() {
        val tr = SprintTimer(SprintMode.BRAKING)
        var t = 0L
        for (v in listOf(110.0, 105.0, 90.0, 75.0, 60.0, 62.0, 70.0)) { tr.onSpeed(t0 + t, v); t += 1000 }
        assertEquals(SprintTimer.State.Ready, tr.state)
    }
}
