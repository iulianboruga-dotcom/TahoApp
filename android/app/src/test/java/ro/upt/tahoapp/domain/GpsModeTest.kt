package ro.upt.tahoapp.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ro.upt.tahoapp.domain.gps.BatteryPolicy
import ro.upt.tahoapp.domain.gps.GpsMode

/**
 * Comutarea automata pe Night la baterie descarcata, si revenirea.
 *
 * Pragul de test este cel implicit, 40%, cu revenire la 50%.
 */
class GpsModeTest {

    private val defaults: (GpsMode) -> Long = { it.defaultIntervalMs }

    private fun decide(
        chosen: GpsMode = GpsMode.MAXIM,
        pct: Int?,
        charging: Boolean = false,
        latched: Boolean = false,
        intervals: (GpsMode) -> Long = defaults
    ) = BatteryPolicy.decide(chosen, pct, charging, latched, 40, intervals)

    @Test
    fun `intervalele implicite sunt 1 Hz, 0,5 Hz si 0,2 Hz`() {
        assertEquals(1_000L, GpsMode.MAXIM.defaultIntervalMs)
        assertEquals(2_000L, GpsMode.MODERAT.defaultIntervalMs)
        assertEquals(5_000L, GpsMode.NIGHT.defaultIntervalMs)
    }

    @Test
    fun `peste prag ramane modul ales`() {
        val d = decide(pct = 41)
        assertEquals(GpsMode.MAXIM, d.effective)
        assertFalse(d.lowBatteryLatched)
    }

    @Test
    fun `sub prag si neconectat trece pe Night`() {
        val d = decide(pct = 39)
        assertEquals(GpsMode.NIGHT, d.effective)
        assertTrue(d.lowBatteryLatched)
    }

    @Test
    fun `sub prag dar la incarcat ramane modul ales`() {
        assertEquals(GpsMode.MAXIM, decide(pct = 20, charging = true).effective)
    }

    @Test
    fun `intre prag si prag plus zece ramane pe Night`() {
        // Fara histerezis, la 41% ar reveni pe Maxim si la 39% ar cobori iar.
        val d = decide(pct = 45, latched = true)
        assertEquals(GpsMode.NIGHT, d.effective)
        assertTrue(d.lowBatteryLatched)
    }

    @Test
    fun `revine la modul ales la prag plus zece`() {
        val d = decide(pct = 50, latched = true)
        assertEquals(GpsMode.MAXIM, d.effective)
        assertFalse(d.lowBatteryLatched)
    }

    @Test
    fun `revine imediat cand e pus la incarcat`() {
        val d = decide(pct = 30, latched = true, charging = true)
        assertEquals(GpsMode.MAXIM, d.effective)
        assertFalse(d.lowBatteryLatched)
    }

    @Test
    fun `se aplica si pentru Moderat`() {
        assertEquals(GpsMode.NIGHT, decide(chosen = GpsMode.MODERAT, pct = 10).effective)
    }

    @Test
    fun `un Custom mai rar decat Night nu este schimbat`() {
        // Trecerea pe Night ar insemna pozitii mai dese, deci consum mai mare.
        val rar: (GpsMode) -> Long = { if (it == GpsMode.CUSTOM) 30_000 else it.defaultIntervalMs }
        assertEquals(GpsMode.CUSTOM, decide(chosen = GpsMode.CUSTOM, pct = 10, intervals = rar).effective)
    }

    @Test
    fun `fara informatie despre baterie se pastreaza starea anterioara`() {
        assertEquals(GpsMode.NIGHT, decide(pct = null, latched = true).effective)
        assertEquals(GpsMode.MAXIM, decide(pct = null, latched = false).effective)
    }

    @Test
    fun `intervalul se limiteaza intre o secunda si zece minute`() {
        assertEquals(1_000L, GpsMode.clampInterval(200))
        assertEquals(600_000L, GpsMode.clampInterval(3_600_000))
        assertEquals(GpsMode.MAXIM, GpsMode.fromName("necunoscut"))
    }
}
