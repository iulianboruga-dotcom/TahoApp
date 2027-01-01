package ro.upt.tahoapp.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ro.upt.tahoapp.domain.model.Activity
import ro.upt.tahoapp.domain.model.CarriedOverHours
import ro.upt.tahoapp.domain.model.DriverStatus
import ro.upt.tahoapp.domain.rules.RestAnalyzer
import ro.upt.tahoapp.domain.rules.RuleEngine561
import java.time.Duration
import java.time.Instant

/**
 * Compensarea repausului saptamanal redus (art. 8 alin. 6).
 */
class WeeklyRestCompensationTest {

    /** Luni, 6 iulie 2026, ora 06:00 UTC. */
    private val luni = Instant.parse("2026-07-06T06:00:00Z")

    private class Timeline(private var cursor: Instant) {
        val activities = mutableListOf<Activity>()
        fun add(status: DriverStatus, hours: Long): Timeline {
            val end = cursor.plus(Duration.ofHours(hours))
            activities += Activity("a${activities.size}", status, cursor, end)
            cursor = end
            return this
        }
        fun drive(h: Long) = add(DriverStatus.DRIVING, h)
        fun rest(h: Long) = add(DriverStatus.REST, h)

        /** Avanseaza timpul fara sa inregistreze nimic: aplicatia a fost oprita. */
        fun skip(h: Long): Timeline {
            cursor = cursor.plus(Duration.ofHours(h))
            return this
        }

        val now: Instant get() = cursor
    }

    private fun timeline() = Timeline(luni)

    @Test
    fun `repausul saptamanal normal nu lasa datorie`() {
        val t = timeline().drive(8).rest(45).drive(4)

        val result = RestAnalyzer.analyze(t.activities, t.now)

        assertTrue(result.compensations.isEmpty())
        assertEquals(Duration.ZERO, result.compensationOwed)
    }

    @Test
    fun `repausul redus de douazeci si patru de ore lasa o datorie de douazeci si una`() {
        val t = timeline().drive(8).rest(24).drive(4)

        val result = RestAnalyzer.analyze(t.activities, t.now)

        assertEquals(1, result.compensations.size)
        assertEquals(Duration.ofHours(21), result.compensationOwed)
    }

    @Test
    fun `un repaus inca in desfasurare nu lasa datorie`() {
        val t = timeline().drive(8)
        // Repausul a inceput acum 25 de ore si continua: poate ajunge la 45.
        val open = Activity("deschis", DriverStatus.REST, t.now, null)
        val now = t.now.plus(Duration.ofHours(25))

        val result = RestAnalyzer.analyze(t.activities + open, now)

        assertTrue(result.compensations.isEmpty())
        assertEquals(Duration.ZERO, result.compensationOwed)
    }

    @Test
    fun `blocul necesar include cele noua ore de care compensarea se ataseaza`() {
        val t = timeline().drive(8).rest(24).drive(4)

        val result = RestAnalyzer.analyze(t.activities, t.now)

        // 21 de ore datorie + 9 ore repaus de care trebuie atasata
        assertEquals(Duration.ofHours(30), result.longestRequiredRestBlock)
    }

    @Test
    fun `termenul cade la sfarsitul celei de-a treia saptamani urmatoare`() {
        val t = timeline().drive(8).rest(24).drive(4)

        val compensation = RestAnalyzer.analyze(t.activities, t.now).compensations.first()

        // Repausul incepe in saptamana 6-12 iulie; a treia saptamana urmatoare
        // se incheie luni, 3 august, la ora 00:00 UTC.
        assertEquals(Instant.parse("2026-08-03T00:00:00Z"), compensation.deadline)
    }

    @Test
    fun `un repaus suficient de lung achita datoria`() {
        val t = timeline()
            .drive(8).rest(24)     // saptamana 1: datorie de 21 de ore
            .skip(150)             // trece in saptamana urmatoare
            .rest(45)              // repaus normal, acopera si cele 30 de ore necesare

        val result = RestAnalyzer.analyze(t.activities, t.now)

        assertEquals(1, result.compensations.size)
        assertTrue(result.compensations.first().isCompensated)
        assertEquals(Duration.ZERO, result.compensationOwed)
    }

    @Test
    fun `un repaus prea scurt nu achita datoria`() {
        val t = timeline()
            .drive(8).rest(24)     // datorie de 21 de ore, blocul necesar este de 30
            .drive(8).rest(20)     // repaus zilnic lung, dar insuficient

        val result = RestAnalyzer.analyze(t.activities, t.now)

        assertEquals(1, result.compensations.size)
        assertFalse(result.compensations.first().isCompensated)
        assertEquals(Duration.ofHours(21), result.compensationOwed)
    }

    @Test
    fun `blocul compensator nu genereaza o datorie noua`() {
        // Fara restrictia unui singur repaus saptamanal pe saptamana, cele 30
        // de ore ar fi socotite repaus saptamanal redus si ar naste alta datorie.
        val t = timeline()
            .drive(8).rest(24)
            .drive(8).rest(30)

        val result = RestAnalyzer.analyze(t.activities, t.now)

        // Ambele repausuri cad in aceeasi saptamana: cel de 30 de ore este
        // repausul saptamanal, deci datoria este de 15 ore, nu 21 plus 15.
        assertEquals(1, result.compensations.size)
        assertEquals(Duration.ofHours(15), result.compensationOwed)
    }

    @Test
    fun `datoria devine restanta dupa termen`() {
        val t = timeline().drive(8).rest(24).drive(4)
        val compensation = RestAnalyzer.analyze(t.activities, t.now).compensations.first()

        val inauntruTermenului = Instant.parse("2026-08-01T00:00:00Z")
        val dupaTermen = Instant.parse("2026-08-05T00:00:00Z")

        assertFalse(compensation.isOverdue(inauntruTermenului))
        assertTrue(compensation.isOverdue(dupaTermen))
    }

    @Test
    fun `motorul de reguli expune datoria in starea de conformitate`() {
        val t = timeline().drive(8).rest(24).drive(4)

        val state = RuleEngine561().evaluate(t.activities, CarriedOverHours.NONE, t.now)

        assertTrue(state.hasRestDebt)
        assertEquals(Duration.ofHours(21), state.restCompensationOwed)
        assertEquals(Duration.ofHours(30), state.restCompensationBlock)
        assertEquals(Instant.parse("2026-08-03T00:00:00Z"), state.restCompensationDeadline)
    }

    @Test
    fun `fara repausuri reduse starea nu contine datorii`() {
        val t = timeline().drive(8).rest(45).drive(4)

        val state = RuleEngine561().evaluate(t.activities, CarriedOverHours.NONE, t.now)

        assertFalse(state.hasRestDebt)
        assertEquals(Duration.ZERO, state.restCompensationOwed)
        assertNull(state.restCompensationDeadline)
    }
}
