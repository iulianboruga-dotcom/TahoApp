package ro.upt.tahoapp.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import ro.upt.tahoapp.domain.detection.SegmentTracker
import ro.upt.tahoapp.domain.model.DriverStatus

/**
 * Comportamentul in prezenta zgomotului GPS si a intreruperilor de semnal.
 *
 * Scenariile reproduc situatii masurate efectiv pe zece zile de functionare,
 * nu cazuri inventate.
 */
class SegmentTrackerNoiseTest {

    private val t0 = 1_000_000L
    private fun sec(n: Long) = n * 1000L
    private fun min(n: Long) = n * 60_000L

    /** Aduce automatul in starea de condus, prin miscare sustinuta un minut. */
    private fun driving(): SegmentTracker {
        val t = SegmentTracker()
        t.onSample(t0, 50.0)
        t.onSample(t0 + min(1), 50.0)
        check(t.state == DriverStatus.DRIVING)
        return t
    }

    // ------------------------------------------------- varfuri izolate de zgomot

    @Test
    fun `un varf izolat de zgomot nu anuleaza fereastra de oprire`() {
        val t = driving()
        val stop = t0 + min(2)
        var transition: SegmentTracker.Transition? = null

        // Stationare cu esantioane la 10 secunde, cu un varf fals la minutul 3.
        var moment = stop
        while (moment <= stop + min(6) && transition == null) {
            val speed = if (moment == stop + min(3)) 12.0 else 0.4
            transition = t.onSample(moment, speed)
            moment += sec(10)
        }

        assertNotNull("oprirea trebuie confirmata in ciuda varfului", transition)
        assertEquals(DriverStatus.REST, transition!!.newState)
        // Momentul consemnat este cel in care a inceput oprirea, nu cel al confirmarii.
        assertEquals(stop, transition.atMillis)
    }

    @Test
    fun `varfuri repetate la fiecare patru minute nu tin perioada deschisa`() {
        // Situatia masurata: 3,5% dintre esantioanele din stationare depasesc pragul,
        // adica un varf la 5-6 minute. Inainte de corectie, perioada ramanea deschisa
        // la nesfarsit.
        val t = driving()
        val stop = t0 + min(2)
        var transition: SegmentTracker.Transition? = null

        var moment = stop
        while (moment <= stop + min(30) && transition == null) {
            val minutesSinceStop = (moment - stop) / 60_000
            val speed = if (minutesSinceStop > 0 && (moment - stop) % min(4) == 0L) 9.0 else 0.2
            transition = t.onSample(moment, speed)
            moment += sec(10)
        }

        assertNotNull("varfurile izolate nu trebuie sa impiedice inchiderea", transition)
        assertEquals(stop, transition!!.atMillis)
    }

    @Test
    fun `miscarea sustinuta un minut anuleaza fereastra de oprire`() {
        val t = driving()
        val stop = t0 + min(2)

        // Doua minute de stationare
        var moment = stop
        while (moment < stop + min(2)) {
            assertNull(t.onSample(moment, 0.3))
            moment += sec(10)
        }

        // Apoi un minut si jumatate de mers real: fereastra trebuie anulata
        val resume = stop + min(2)
        moment = resume
        while (moment <= resume + min(2)) {
            assertNull(t.onSample(moment, 45.0))
            moment += sec(10)
        }

        // O noua oprire porneste o fereastra noua, nu o continua pe cea veche
        val stop2 = resume + min(3)
        var transition: SegmentTracker.Transition? = null
        moment = stop2
        while (moment <= stop2 + min(6) && transition == null) {
            transition = t.onSample(moment, 0.2)
            moment += sec(10)
        }

        assertNotNull(transition)
        assertEquals(stop2, transition!!.atMillis)
    }

    // ------------------------------------------------------ tact fara esantioane

    @Test
    fun `tactul inchide perioada cand semnalul se pierde`() {
        val t = driving()
        val stop = t0 + min(2)

        // Un singur esantion de stationare, apoi semnalul dispare
        assertNull(t.onSample(stop, 0.0))

        // Fara tact, nimic nu s-ar mai evalua
        assertNull(t.onTick(stop + min(3)))

        val transition = t.onTick(stop + min(6))
        assertNotNull("tactul trebuie sa inchida perioada", transition)
        assertEquals(DriverStatus.REST, transition!!.newState)
        assertEquals(stop, transition.atMillis)
    }

    @Test
    fun `tactul nu face nimic in repaus`() {
        val t = SegmentTracker()
        assertNull(t.onTick(t0 + min(60)))
        assertEquals(DriverStatus.REST, t.state)
    }

    @Test
    fun `tactul nu inchide o perioada in care vehiculul se misca`() {
        val t = driving()
        t.onSample(t0 + min(2), 60.0)

        assertNull(t.onTick(t0 + min(90)))
        assertEquals(DriverStatus.DRIVING, t.state)
    }

    // ------------------------------------------------- alinierea starii din afara

    @Test
    fun `alinierea starii sterge ferestrele in curs`() {
        val t = driving()
        t.onSample(t0 + min(2), 0.0)      // porneste fereastra de oprire

        t.overrideState(DriverStatus.DRIVING)

        // Fereastra a fost stearsa: nu se inchide la momentul initial
        assertNull(t.onTick(t0 + min(10)))
        assertEquals(DriverStatus.DRIVING, t.state)
    }

    @Test
    fun `dupa aliniere la condus, oprirea se detecteaza normal`() {
        val t = SegmentTracker()
        t.overrideState(DriverStatus.DRIVING)

        val stop = t0 + min(1)
        var transition: SegmentTracker.Transition? = null
        var moment = stop
        while (moment <= stop + min(6) && transition == null) {
            transition = t.onSample(moment, 0.1)
            moment += sec(10)
        }

        assertNotNull(transition)
        assertEquals(stop, transition!!.atMillis)
    }
}
