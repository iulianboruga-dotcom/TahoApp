package ro.upt.tahoapp.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ro.upt.tahoapp.domain.model.Activity
import ro.upt.tahoapp.domain.model.CarriedOverHours
import ro.upt.tahoapp.domain.model.DriverStatus
import ro.upt.tahoapp.domain.model.LimitKind
import ro.upt.tahoapp.domain.rules.RuleEngine561
import java.time.Duration
import java.time.Instant

/**
 * Verifica asamblarea celor trei analize intr-o singura evaluare.
 */
class RuleEngine561Test {

    private val engine = RuleEngine561()
    private val luni = Instant.parse("2026-07-06T06:00:00Z")

    private class Timeline(private var cursor: Instant) {
        val activities = mutableListOf<Activity>()
        fun add(status: DriverStatus, minutes: Long): Timeline {
            val end = cursor.plus(Duration.ofMinutes(minutes))
            activities += Activity("a${activities.size}", status, cursor, end)
            cursor = end
            return this
        }
        fun open(status: DriverStatus): Timeline {
            activities += Activity("open", status, cursor, null)
            return this
        }
        fun driveMin(m: Long) = add(DriverStatus.DRIVING, m)
        fun restMin(m: Long) = add(DriverStatus.REST, m)
        val now: Instant get() = cursor
    }

    @Test
    fun `evaluarea unei zile obisnuite`() {
        val t = Timeline(luni)
            .driveMin(240)     // 4 ore
            .restMin(45)       // pauza valida
            .driveMin(120)     // inca 2 ore

        val state = engine.evaluate(t.activities, CarriedOverHours.NONE, t.now)

        assertEquals(Duration.ofHours(2), state.continuousDriving)
        assertEquals(Duration.ofHours(6), state.dailyDriving)
        assertEquals(Duration.ofHours(6), state.weeklyDriving)
        assertFalse(state.hasViolations)
    }

    @Test
    fun `limita care restrange efectiv este cea continua la inceputul saptamanii`() {
        val t = Timeline(luni).driveMin(240)

        val state = engine.evaluate(t.activities, CarriedOverHours.NONE, t.now)

        assertEquals(Duration.ofMinutes(30), state.remainingEffective)
        assertEquals(LimitKind.CONTINUOUS, state.bindingLimit)
    }

    @Test
    fun `limita bisaptamanala poate deveni cea care restrange`() {
        val t = Timeline(luni).driveMin(60)
        val carried = CarriedOverHours(
            previousWeek = Duration.ofHours(88),
            declared = true
        )

        val state = engine.evaluate(t.activities, carried, t.now)

        assertEquals(LimitKind.BIWEEKLY, state.bindingLimit)
        assertEquals(Duration.ofHours(1), state.remainingEffective)
    }

    @Test
    fun `starea curenta este preluata din ultima activitate`() {
        val t = Timeline(luni).driveMin(120).restMin(30).open(DriverStatus.WORK)
        val now = t.now.plus(Duration.ofMinutes(20))

        val state = engine.evaluate(t.activities, CarriedOverHours.NONE, now)

        assertEquals(DriverStatus.WORK, state.currentStatus)
        assertEquals(t.now, state.currentStatusSince)
    }

    @Test
    fun `cifrele saptamanale sunt marcate aproximative fara istoric declarat`() {
        val t = Timeline(luni).driveMin(60)

        val faraIstoric = engine.evaluate(t.activities, CarriedOverHours.NONE, t.now)
        val cuIstoric = engine.evaluate(
            t.activities,
            CarriedOverHours(declared = true),
            t.now
        )

        assertTrue(faraIstoric.weeklyFiguresApproximate)
        assertFalse(cuIstoric.weeklyFiguresApproximate)
    }

    @Test
    fun `incalcarile din toate analizele sunt reunite si ordonate cronologic`() {
        val t = Timeline(luni)
            .driveMin(300)     // depaseste condusul continuu
            .restMin(45)
            .driveMin(300)     // si inca o data

        val state = engine.evaluate(t.activities, CarriedOverHours.NONE, t.now)

        assertTrue(state.violations.size >= 2)
        assertEquals(
            state.violations.sortedBy { it.occurredAt },
            state.violations
        )
    }

    @Test
    fun `evaluarea fara nicio activitate nu esueaza`() {
        val state = engine.evaluate(emptyList(), CarriedOverHours.NONE, luni)

        assertEquals(DriverStatus.REST, state.currentStatus)
        assertEquals(Duration.ZERO, state.continuousDriving)
        assertEquals(
            Duration.ofMinutes(270),
            state.remainingContinuous
        )
        assertFalse(state.hasViolations)
    }

    @Test
    fun `fereastra necesara acopera trei saptamani`() {
        val window = engine.requiredWindow(luni)

        assertTrue(Duration.between(window, luni) >= Duration.ofDays(14))
    }
}
