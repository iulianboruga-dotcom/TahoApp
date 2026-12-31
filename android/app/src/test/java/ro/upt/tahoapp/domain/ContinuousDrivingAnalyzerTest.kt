package ro.upt.tahoapp.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ro.upt.tahoapp.domain.model.Activity
import ro.upt.tahoapp.domain.model.DriverStatus
import ro.upt.tahoapp.domain.model.ViolationType
import ro.upt.tahoapp.domain.rules.ContinuousDrivingAnalyzer
import java.time.Duration
import java.time.Instant

/**
 * Acopera scenariile ST2 - ST5 din specificatia cerintelor.
 */
class ContinuousDrivingAnalyzerTest {

    private val start = Instant.parse("2026-07-08T06:00:00Z")

    /** Constructor de scenarii: activitati puse cap la cap, in ordine. */
    private class Timeline(private var cursor: Instant) {
        val activities = mutableListOf<Activity>()

        fun add(status: DriverStatus, minutes: Long): Timeline {
            val end = cursor.plus(Duration.ofMinutes(minutes))
            activities += Activity("a${activities.size}", status, cursor, end)
            cursor = end
            return this
        }

        fun drive(minutes: Long) = add(DriverStatus.DRIVING, minutes)
        fun rest(minutes: Long) = add(DriverStatus.REST, minutes)
        fun work(minutes: Long) = add(DriverStatus.WORK, minutes)

        val now: Instant get() = cursor
    }

    private fun timeline() = Timeline(start)

    // ------------------------------------------------------------- acumulare

    @Test
    fun `conducerea neintrerupta se acumuleaza`() {
        val t = timeline().drive(240)

        val result = ContinuousDrivingAnalyzer.analyze(t.activities, t.now)

        assertEquals(Duration.ofHours(4), result.accumulated)
        assertEquals(Duration.ofMinutes(30), result.remaining)
        assertFalse(result.limitExceeded)
        assertTrue(result.violations.isEmpty())
    }

    @Test
    fun `perioada in curs se ia in calcul`() {
        val deschisa = Activity("x", DriverStatus.DRIVING, start, null)
        val now = start.plus(Duration.ofMinutes(90))

        val result = ContinuousDrivingAnalyzer.analyze(listOf(deschisa), now)

        assertEquals(Duration.ofMinutes(90), result.accumulated)
        assertEquals(start, result.stretchStart)
    }

    // ------------------------------------------------------------ ST3: pauza scurta

    @Test
    fun `oprirea de douazeci de minute nu reseteaza contorul`() {
        val t = timeline().drive(240).rest(20).drive(30)

        val result = ContinuousDrivingAnalyzer.analyze(t.activities, t.now)

        // 4h + 30 min: pauza de 20 de minute nu reseteaza contorul
        assertEquals(Duration.ofMinutes(270), result.accumulated)

        // Dar, avand cel putin 15 minute, ea constituie prima parte a unei
        // pauze fractionate: o pauza de 30 de minute ar completa-o.
        assertTrue(result.splitBreakPending)
    }

    @Test
    fun `pauza sub cincisprezece minute nu deschide o pauza fractionata`() {
        val t = timeline().drive(60).rest(10).drive(60)

        val result = ContinuousDrivingAnalyzer.analyze(t.activities, t.now)

        assertEquals(Duration.ofHours(2), result.accumulated)
        assertFalse(result.splitBreakPending)
    }

    // ------------------------------------------------------- ST4: pauza valida

    @Test
    fun `pauza de patruzeci si cinci de minute reseteaza contorul`() {
        val t = timeline().drive(240).rest(45).drive(30)

        val result = ContinuousDrivingAnalyzer.analyze(t.activities, t.now)

        assertEquals(Duration.ofMinutes(30), result.accumulated)
        assertTrue(result.violations.isEmpty())
    }

    @Test
    fun `pauza fractionata cincisprezece apoi treizeci este valida`() {
        val t = timeline()
            .drive(120)
            .rest(15)      // prima parte
            .drive(60)
            .rest(30)      // a doua parte, completeaza pauza
            .drive(20)

        val result = ContinuousDrivingAnalyzer.analyze(t.activities, t.now)

        assertEquals(Duration.ofMinutes(20), result.accumulated)
        assertFalse(result.splitBreakPending)
    }

    // ------------------------------------------------- ST5: ordinea inversa

    @Test
    fun `pauza fractionata treizeci apoi cincisprezece nu este valida`() {
        val t = timeline()
            .drive(120)
            .rest(30)      // ar putea parea prima parte
            .drive(60)
            .rest(15)      // dar a doua parte trebuie sa aiba minimum 30
            .drive(20)

        val result = ContinuousDrivingAnalyzer.analyze(t.activities, t.now)

        // Nimic nu s-a resetat: 120 + 60 + 20 de minute de condus
        assertEquals(Duration.ofMinutes(200), result.accumulated)
        assertTrue(result.splitBreakPending)
    }

    // --------------------------------------------------------------- munca

    @Test
    fun `munca opreste acumularea dar nu reseteaza contorul`() {
        val t = timeline().drive(240).work(60).drive(20)

        val result = ContinuousDrivingAnalyzer.analyze(t.activities, t.now)

        // Ora de descarcat marfa nu este pauza
        assertEquals(Duration.ofMinutes(260), result.accumulated)
    }

    @Test
    fun `disponibilitatea constituie pauza, ca la tahograf`() {
        val t = timeline().drive(240).add(DriverStatus.AVAILABILITY, 50).drive(20)

        val result = ContinuousDrivingAnalyzer.analyze(t.activities, t.now)

        assertEquals(Duration.ofMinutes(20), result.accumulated)
    }

    @Test
    fun `disponibilitate urmata de repaus face o singura pauza`() {
        val t = timeline().drive(240).add(DriverStatus.AVAILABILITY, 20).rest(25).drive(20)

        val result = ContinuousDrivingAnalyzer.analyze(t.activities, t.now)

        assertEquals(Duration.ofMinutes(20), result.accumulated)
    }

    @Test
    fun `disponibilitate sub 15 minute nu conteaza`() {
        val t = timeline().drive(240).add(DriverStatus.AVAILABILITY, 10).drive(20)

        val result = ContinuousDrivingAnalyzer.analyze(t.activities, t.now)

        assertEquals(Duration.ofMinutes(260), result.accumulated)
    }

    // ----------------------------------------------------------- depasire

    @Test
    fun `depasirea limitei produce o incalcare la momentul exact`() {
        val t = timeline().drive(300)   // 5 ore fara pauza

        val result = ContinuousDrivingAnalyzer.analyze(t.activities, t.now)

        assertTrue(result.limitExceeded)
        assertEquals(1, result.violations.size)

        val violation = result.violations.first()
        assertEquals(ViolationType.CONTINUOUS_DRIVING, violation.type)
        // limita s-a atins la 4h30 dupa plecare, nu la sfarsitul perioadei
        assertEquals(start.plus(Duration.ofMinutes(270)), violation.occurredAt)
        assertEquals(Duration.ofMinutes(30), violation.exceededBy)
    }

    @Test
    fun `o incalcare inchisa printr-o pauza nu se repeta dupa reluare`() {
        val t = timeline().drive(300).rest(45).drive(60)

        val result = ContinuousDrivingAnalyzer.analyze(t.activities, t.now)

        assertEquals(1, result.violations.size)
        assertEquals(Duration.ofHours(1), result.accumulated)
        assertFalse(result.limitExceeded)
    }

    @Test
    fun `doua serii depasite produc doua incalcari`() {
        val t = timeline()
            .drive(300).rest(45)
            .drive(290).rest(45)
            .drive(10)

        val result = ContinuousDrivingAnalyzer.analyze(t.activities, t.now)

        assertEquals(2, result.violations.size)
        assertEquals(Duration.ofMinutes(30), result.violations[0].exceededBy)
        assertEquals(Duration.ofMinutes(20), result.violations[1].exceededBy)
    }

    @Test
    fun `momentul ultimei pauze valide este retinut`() {
        val t = timeline().drive(240).rest(45)
        val asteptat = t.now

        val result = ContinuousDrivingAnalyzer.analyze(t.activities, t.now)

        assertEquals(asteptat, result.lastBreakEnd)
    }
}
