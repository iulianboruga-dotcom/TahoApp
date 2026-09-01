package ro.upt.tahoapp.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import ro.upt.tahoapp.domain.model.Activity
import ro.upt.tahoapp.domain.model.CarriedOverHours
import ro.upt.tahoapp.domain.model.DriverStatus
import ro.upt.tahoapp.domain.notifications.DriverWarning
import ro.upt.tahoapp.domain.notifications.WarningEvaluator
import ro.upt.tahoapp.domain.rules.RuleEngine561
import java.time.Duration
import java.time.Instant

/**
 * Acopera cerintele CF13 - CF16.
 */
class WarningEvaluatorTest {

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
        val now: Instant get() = cursor
    }

    private fun warningsAfter(t: Timeline, extraMinutes: Long): List<DriverWarning> {
        val now = t.now.plus(Duration.ofMinutes(extraMinutes))
        val state = engine.evaluate(t.activities, CarriedOverHours.NONE, now)
        return WarningEvaluator.evaluate(state)
    }

    // ------------------------------------------------- CF13: condus continuu

    @Test
    fun `dupa doua ore de condus nu se avertizeaza nimic`() {
        val t = Timeline(luni).open(DriverStatus.DRIVING)

        assertTrue(warningsAfter(t, 120).isEmpty())
    }

    @Test
    fun `la patru ore apare avertizarea de treizeci de minute`() {
        val t = Timeline(luni).open(DriverStatus.DRIVING)

        val warnings = warningsAfter(t, 240)
            .filterIsInstance<DriverWarning.ContinuousDrivingApproaching>()

        assertEquals(1, warnings.size)
        assertEquals(30L, warnings.first().thresholdMinutes)
        assertEquals(Duration.ofMinutes(30), warnings.first().remaining)
    }

    @Test
    fun `la patru ore si un sfert apar ambele praguri`() {
        val t = Timeline(luni).open(DriverStatus.DRIVING)

        val praguri = warningsAfter(t, 255)
            .filterIsInstance<DriverWarning.ContinuousDrivingApproaching>()
            .map { it.thresholdMinutes }
            .sorted()

        assertEquals(listOf(15L, 30L), praguri)
    }

    @Test
    fun `la patru ore si jumatate pauza devine obligatorie`() {
        val t = Timeline(luni).open(DriverStatus.DRIVING)

        val warnings = warningsAfter(t, 270)

        assertTrue(warnings.any { it is DriverWarning.ContinuousDrivingDue })
    }

    @Test
    fun `in repaus nu se avertizeaza despre condusul continuu`() {
        val t = Timeline(luni).add(DriverStatus.DRIVING, 260).open(DriverStatus.REST)

        val warnings = warningsAfter(t, 5)

        assertTrue(warnings.none { it is DriverWarning.ContinuousDrivingApproaching })
    }

    // ------------------------------------------------------ CF15: pauza gata

    @Test
    fun `pauza de patruzeci si cinci de minute produce confirmarea`() {
        val t = Timeline(luni).add(DriverStatus.DRIVING, 240).open(DriverStatus.REST)

        assertTrue(warningsAfter(t, 30).none { it is DriverWarning.BreakCompleted })
        assertTrue(warningsAfter(t, 45).any { it is DriverWarning.BreakCompleted })
    }

    // ------------------------------------------------------ CF16: depasiri

    @Test
    fun `depasirea limitei continue produce o avertizare distincta`() {
        val t = Timeline(luni).add(DriverStatus.DRIVING, 300).open(DriverStatus.REST)

        val warnings = warningsAfter(t, 1).filterIsInstance<DriverWarning.LimitExceeded>()

        assertEquals(1, warnings.size)
        assertEquals(Duration.ofMinutes(30), warnings.first().exceededBy)
    }

    // ------------------------------------------- identitate si repetabilitate

    @Test
    fun `aceeasi situatie produce aceleasi chei`() {
        val t = Timeline(luni).open(DriverStatus.DRIVING)

        val prima = warningsAfter(t, 250).map { it.key }.toSet()
        val adoua = warningsAfter(t, 251).map { it.key }.toSet()

        assertEquals(prima, adoua)
    }

    @Test
    fun `dupa pauza cheile de condus continuu dispar`() {
        val inainte = Timeline(luni).open(DriverStatus.DRIVING)
        val cheiInainte = warningsAfter(inainte, 250)
            .filterIsInstance<DriverWarning.ContinuousDrivingApproaching>()
        assertTrue(cheiInainte.isNotEmpty())

        val dupa = Timeline(luni)
            .add(DriverStatus.DRIVING, 250)
            .add(DriverStatus.REST, 45)
            .open(DriverStatus.DRIVING)

        val cheiDupa = warningsAfter(dupa, 10)
            .filterIsInstance<DriverWarning.ContinuousDrivingApproaching>()
        assertTrue(cheiDupa.isEmpty())
    }
}
