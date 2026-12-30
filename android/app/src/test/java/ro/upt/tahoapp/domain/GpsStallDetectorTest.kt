package ro.upt.tahoapp.domain

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ro.upt.tahoapp.domain.context.GpsStallDetector

class GpsStallDetectorTest {

    private val t0 = 1_800_000_000_000L
    private fun min(m: Int) = t0 + m * 60_000L

    @Test
    fun `GPS blocat in mers - se anunta o singura data`() {
        val d = GpsStallDetector()
        d.onFix(min(0), 28.40, -16.33, 3.0)
        // 20 de minute numai pozitii de retea, deplasandu-se ~8 km
        for (m in 1..20) d.onFix(min(m), 28.40 + m * 0.004, -16.33, 40.0)
        assertFalse(d.check(min(5)))            // prea devreme
        assertTrue(d.check(min(12)))
        assertFalse(d.check(min(20)))           // o singura data pe episod
    }

    @Test
    fun `in casa, fara semnal si fara deplasare, nu se anunta`() {
        val d = GpsStallDetector()
        d.onFix(min(0), 28.39, -16.50, 4.0)
        for (m in 1..40) d.onFix(min(m), 28.39 + (m % 2) * 0.0003, -16.50, 45.0)
        assertFalse(d.check(min(40)))
    }

    @Test
    fun `o pozitie precisa incheie episodul`() {
        val d = GpsStallDetector()
        d.onFix(min(0), 28.40, -16.33, 3.0)
        for (m in 1..20) d.onFix(min(m), 28.40 + m * 0.004, -16.33, 40.0)
        assertTrue(d.check(min(20)))
        d.onFix(min(21), 28.49, -16.33, 3.0)
        for (m in 22..40) d.onFix(min(m), 28.49 + (m - 21) * 0.004, -16.33, 40.0)
        assertTrue(d.check(min(40)))
    }
}
