package ro.upt.tahoapp.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import ro.upt.tahoapp.domain.sensors.SensorWindow

class SensorWindowTest {

    @Test
    fun `o secunda se inchide la primul esantion din secunda urmatoare`() {
        val w = SensorWindow()
        for (i in 0 until 50) assertNull(w.addAccel(10_000L + i * 20, 0.0, 0.0, 9.81))
        val s = w.addAccel(11_000L, 0.0, 0.0, 9.81)
        assertNotNull(s)
        assertEquals(10_000L, s!!.timeUtc)
        assertEquals(50, s.accSamples)
        assertEquals(9.81, s.accMagMean!!, 1e-9)
        assertEquals(0.0, s.azVar!!, 1e-9)
    }

    @Test
    fun `vibratia apare in varianta, nu in medie`() {
        val w = SensorWindow()
        for (i in 0 until 50) w.addAccel(i * 20L, 0.0, 0.0, if (i % 2 == 0) 10.81 else 8.81)
        val s = w.flush()!!
        assertEquals(1.0, s.azVar!!, 1e-9)
        assertEquals(8.81, s.accMagMin!!, 1e-9)
        assertEquals(10.81, s.accMagMax!!, 1e-9)
    }

    @Test
    fun `fara giroscop, valorile lui raman goale`() {
        val w = SensorWindow()
        w.addAccel(0, 1.0, 0.0, 0.0)
        val s = w.flush()!!
        assertEquals(0, s.gyroSamples)
        assertNull(s.gxRms)
    }

    @Test
    fun `rms-ul vitezei unghiulare`() {
        val w = SensorWindow()
        w.addGyro(0, 3.0, 0.0, 0.0)
        w.addGyro(10, -3.0, 0.0, 0.0)
        val s = w.flush()!!
        assertEquals(3.0, s.gxRms!!, 1e-9)
        assertEquals(0, s.accSamples)
        assertNull(s.accMagMean)
    }
}
