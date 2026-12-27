package ro.upt.tahoapp.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import ro.upt.tahoapp.domain.sprint.LaunchDetector
import kotlin.math.sin

class LaunchDetectorTest {

    /** Telefon inclinat; vibratie de motor 30 Hz, 0,5 m/s²; de la [launchAt] ms, acceleratie [a] pe x. */
    private fun run(d: LaunchDetector, launchAt: Long?, a: Double = 3.0, untilMs: Long = 5000): Long? {
        var found: Long? = null
        var t = 0L
        while (t <= untilMs) {
            val vib = 0.5 * sin(2 * Math.PI * 30 * t / 1000.0)
            val ax = if (launchAt != null && t >= launchAt) a else 0.0
            d.onAccel(t, 2.0 + ax + vib, 9.5 + vib, 1.0)?.let { found = it }
            t += 5                                // 200 Hz
        }
        return found
    }

    @Test
    fun `plecarea se detecteaza la cateva sutimi`() {
        val t = run(LaunchDetector(), launchAt = 3000)!!
        assertEquals(3000.0, t.toDouble(), 60.0)
    }

    @Test
    fun `vibratia motorului la ralanti nu e plecare`() {
        assertNull(run(LaunchDetector(), launchAt = null))
    }

    @Test
    fun `inainte de o secunda de referinta nu se decide nimic`() {
        assertNull(run(LaunchDetector(), launchAt = 300, untilMs = 1000))
    }
}
