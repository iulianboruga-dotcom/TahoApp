package ro.upt.tahoapp.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import ro.upt.tahoapp.domain.detection.MinuteTracker
import ro.upt.tahoapp.domain.model.DriverStatus

/**
 * Detectarea minut cu minut, pe trasee sintetice la 1 Hz.
 *
 * Un grad de latitudine are ~111 km, deci 0,0001° ≈ 11 m.
 */
class MinuteTrackerTest {

    private val t0 = 1_800_000_000_000L - (1_800_000_000_000L % 60_000) // inceput de minut
    private val lat0 = 28.39
    private val lon0 = -16.50

    /** Un traseu: (secunda, viteza km/h); pozitia avanseaza cu viteza data. */
    private fun feed(tr: MinuteTracker, from: Int, to: Int, speed: Double, acc: Double = 8.0,
                     start: Double = 0.0, noise: Boolean = false, reported: Double? = null): Double {
        var meters = start
        for (s in from until to) {
            meters += speed / 3.6
            val jitter = if (noise) ((s * 7919) % 21 - 10) / 111_320.0 else 0.0
            val v = if (noise && s % 300 == 0) 9.0 else reported ?: speed
            tr.onSample(t0 + s * 1000L, lat0 + meters / 111_320.0 + jitter, lon0, v, acc)
        }
        return meters
    }

    private fun run(tr: MinuteTracker, untilSecond: Int): List<MinuteTracker.Transition> {
        val out = mutableListOf<MinuteTracker.Transition>()
        var s = 0
        while (s <= untilSecond) { out += tr.onTick(t0 + s * 1000L); s += 30 }
        return out
    }

    @Test
    fun `telefonul nemiscat, cu varfuri false de viteza, nu conduce`() {
        val tr = MinuteTracker()
        feed(tr, 0, 3600, 0.0, noise = true)
        assertTrue(run(tr, 3600).isEmpty())
        assertEquals(DriverStatus.REST, tr.state)
    }

    @Test
    fun `condusul incepe la inceputul primului minut in miscare`() {
        val tr = MinuteTracker()
        val m = feed(tr, 0, 300, 0.0)          // 5 min pe loc
        feed(tr, 300, 900, 50.0, start = m)    // de la minutul 5, 50 km/h
        val t = run(tr, 1000)
        assertEquals(DriverStatus.DRIVING, t.first().newState)
        assertEquals(t0 + 300_000, t.first().atMillis)
    }

    @Test
    fun `o oprire de doua minute intrerupe condusul, ca la tahograf`() {
        val tr = MinuteTracker()
        var m = feed(tr, 0, 60, 0.0)
        m = feed(tr, 60, 600, 50.0, start = m)
        m = feed(tr, 600, 720, 0.0, start = m)  // 2 min oprit
        feed(tr, 720, 1200, 50.0, start = m)
        val t = run(tr, 1300).map { it.newState to (it.atMillis - t0) / 60_000 }
        assertEquals(
            listOf(DriverStatus.DRIVING to 1L, DriverStatus.REST to 10L, DriverStatus.DRIVING to 12L),
            t
        )
    }

    @Test
    fun `un minut fara semnal in mijlocul condusului nu il intrerupe`() {
        val tr = MinuteTracker()
        var m = feed(tr, 0, 60, 0.0)
        m = feed(tr, 60, 600, 50.0, start = m)
        m += 60 * 50 / 3.6                       // tunel: un minut fara pozitii, dar deplasare
        feed(tr, 660, 1200, 50.0, start = m)
        val t = run(tr, 1300)
        assertEquals(1, t.size)
        assertEquals(DriverStatus.DRIVING, t.single().newState)
    }

    @Test
    fun `pozitiile imprecise nu declanseaza condusul`() {
        val tr = MinuteTracker()
        var m = feed(tr, 0, 60, 0.0)
        feed(tr, 60, 600, 50.0, acc = 40.0, start = m)
        assertTrue(run(tr, 700).isEmpty())
    }

    @Test
    fun `mersul lent, cu viteza raportata gresit, conteaza dupa deplasare`() {
        // 6 km/h reali (100 m pe minut), dar receptorul raporteaza 2 km/h.
        val tr = MinuteTracker()
        val m = feed(tr, 0, 60, 0.0)
        feed(tr, 60, 300, 6.0, start = m, reported = 2.0)
        assertTrue(run(tr, 400).any { it.newState == DriverStatus.DRIVING })
    }

    @Test
    fun `minutul nu se decide inainte sa vina pozitia de dupa el`() {
        val tr = MinuteTracker()
        val m = feed(tr, 0, 60, 0.0)
        feed(tr, 60, 125, 50.0, start = m)
        // La 2:00 + 15 s, minutul 1 are deja pozitia de dupa: se decide.
        assertEquals(1, tr.onTick(t0 + 135_000).size)
    }

    @Test
    fun `alegerea manuala aliniaza starea`() {
        val tr = MinuteTracker()
        tr.overrideState(DriverStatus.WORK)
        feed(tr, 0, 600, 0.0)
        assertTrue(run(tr, 700).isEmpty())
        assertEquals(DriverStatus.WORK, tr.state)
    }
}
