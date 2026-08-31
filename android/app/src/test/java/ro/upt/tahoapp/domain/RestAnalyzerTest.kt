package ro.upt.tahoapp.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import ro.upt.tahoapp.domain.model.Activity
import ro.upt.tahoapp.domain.model.DriverStatus
import ro.upt.tahoapp.domain.model.ViolationType
import ro.upt.tahoapp.domain.rules.RestAnalyzer
import ro.upt.tahoapp.domain.rules.RestKind
import java.time.Duration
import java.time.Instant

class RestAnalyzerTest {

    private val start = Instant.parse("2026-07-06T06:00:00Z")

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
        val now: Instant get() = cursor
    }

    private fun timeline() = Timeline(start)

    @Test
    fun `repausurile se clasifica dupa durata`() {
        val t = timeline()
            .drive(4).rest(9)     // zilnic redus
            .drive(4).rest(11)    // zilnic normal
            .drive(4).rest(24)    // saptamanal redus
            .drive(4).rest(45)    // saptamanal normal

        val kinds = RestAnalyzer.analyze(t.activities, t.now).restPeriods.map { it.kind }

        assertEquals(
            listOf(
                RestKind.DAILY_REDUCED,
                RestKind.DAILY_REGULAR,
                RestKind.WEEKLY_REDUCED,
                RestKind.WEEKLY_REGULAR
            ),
            kinds
        )
    }

    @Test
    fun `o pauza sub noua ore nu este repaus`() {
        val t = timeline().drive(4).rest(8).drive(2)

        assertTrue(RestAnalyzer.analyze(t.activities, t.now).restPeriods.isEmpty())
    }

    @Test
    fun `trei repausuri reduse sunt permise`() {
        val t = timeline()
            .drive(9).rest(9)
            .drive(9).rest(9)
            .drive(9).rest(9)

        val result = RestAnalyzer.analyze(t.activities, t.now)

        assertEquals(3, result.reducedDailyRestsUsed)
        assertEquals(0, result.reducedDailyRestsRemaining)
        assertTrue(result.violations.none { it.type == ViolationType.INSUFFICIENT_DAILY_REST })
    }

    @Test
    fun `al patrulea repaus redus este incalcare`() {
        val t = timeline()
            .drive(9).rest(9)
            .drive(9).rest(9)
            .drive(9).rest(9)
            .drive(9).rest(9)

        val incalcari = RestAnalyzer.analyze(t.activities, t.now)
            .violations.filter { it.type == ViolationType.INSUFFICIENT_DAILY_REST }

        assertEquals(1, incalcari.size)
    }

    @Test
    fun `repausul saptamanal reseteaza contorul de reduceri`() {
        val t = timeline()
            .drive(9).rest(9)
            .drive(9).rest(9)
            .drive(9).rest(45)    // repaus saptamanal
            .drive(9).rest(9)

        val result = RestAnalyzer.analyze(t.activities, t.now)

        assertEquals(1, result.reducedDailyRestsUsed)
        assertEquals(2, result.reducedDailyRestsRemaining)
    }

    @Test
    fun `sase zile fara repaus saptamanal produc o incalcare`() {
        val t = timeline().rest(45)   // ultimul repaus saptamanal
        // apoi sapte zile de activitate, fara alt repaus saptamanal
        repeat(7) { t.drive(9).rest(11).drive(2).rest(2) }

        val incalcari = RestAnalyzer.analyze(t.activities, t.now)
            .violations.filter { it.type == ViolationType.INSUFFICIENT_WEEKLY_REST }

        assertEquals(1, incalcari.size)
    }

    @Test
    fun `un interval de peste douazeci si patru de ore intre repausuri este incalcare`() {
        val t = timeline()
            .rest(11)
            .drive(9).add(DriverStatus.WORK, 8).drive(8)   // 25 de ore fara repaus
            .rest(11)

        val incalcari = RestAnalyzer.analyze(t.activities, t.now)
            .violations.filter { it.type == ViolationType.INSUFFICIENT_DAILY_REST }

        assertEquals(1, incalcari.size)
    }
}
