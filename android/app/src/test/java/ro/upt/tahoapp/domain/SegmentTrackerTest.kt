package ro.upt.tahoapp.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import ro.upt.tahoapp.domain.model.DriverStatus
import ro.upt.tahoapp.domain.detection.SegmentTracker

class SegmentTrackerTest {

    private val t0 = 1_000_000L
    private fun min(n: Long) = n * 60_000L

    @Test
    fun `viteza reziduala in stationare nu porneste condusul`() {
        val tracker = SegmentTracker()
        // 3 km/h este zgomot GPS tipic cand vehiculul sta pe loc.
        repeat(30) { i ->
            assertNull(tracker.onSample(t0 + i * 10_000L, 3.0))
        }
        assertEquals(DriverStatus.REST, tracker.state)
    }

    @Test
    fun `miscarea mentinuta un minut porneste condusul`() {
        val tracker = SegmentTracker()
        assertNull(tracker.onSample(t0, 40.0))
        assertNull(tracker.onSample(t0 + 30_000, 45.0))

        val transition = tracker.onSample(t0 + 60_000, 50.0)

        assertEquals(DriverStatus.DRIVING, transition!!.newState)
        // Perioada incepe cand a inceput miscarea, nu cand s-a confirmat.
        assertEquals(t0, transition!!.atMillis)
    }

    @Test
    fun `oprirea scurta la semafor nu incheie perioada de condus`() {
        val tracker = drivingTracker()
        var time = t0 + min(10)

        // doua minute oprit, apoi se reia deplasarea
        repeat(12) { tracker.onSample(time, 0.0); time += 10_000 }
        assertEquals(DriverStatus.DRIVING, tracker.state)

        tracker.onSample(time, 30.0)
        assertEquals(DriverStatus.DRIVING, tracker.state)
    }

    @Test
    fun `oprirea de cinci minute incheie perioada de condus`() {
        val tracker = drivingTracker()
        val stopStart = t0 + min(10)
        var time = stopStart
        var transition: SegmentTracker.Transition? = null

        repeat(31) {
            transition = transition ?: tracker.onSample(time, 0.0)
            time += 10_000
        }

        assertEquals(DriverStatus.REST, transition!!.newState)
        assertEquals(stopStart, transition!!.atMillis)
    }

    private fun drivingTracker(): SegmentTracker {
        val tracker = SegmentTracker()
        tracker.onSample(t0, 50.0)
        tracker.onSample(t0 + 60_000, 50.0)
        check(tracker.state == DriverStatus.DRIVING)
        return tracker
    }
}
