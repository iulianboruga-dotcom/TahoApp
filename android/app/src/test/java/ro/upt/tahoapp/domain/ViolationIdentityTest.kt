package ro.upt.tahoapp.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ro.upt.tahoapp.domain.model.Activity
import ro.upt.tahoapp.domain.model.CarriedOverHours
import ro.upt.tahoapp.domain.model.DriverStatus
import ro.upt.tahoapp.domain.model.ViolationType
import ro.upt.tahoapp.domain.notifications.DriverWarning
import ro.upt.tahoapp.domain.notifications.WarningEvaluator
import ro.upt.tahoapp.domain.rules.DrivingLimitsAnalyzer
import ro.upt.tahoapp.domain.rules.RuleEngine561
import java.time.Duration
import java.time.Instant

/**
 * O incalcare trebuie sa aiba identitate stabila.
 *
 * Inainte de corectie, incalcarile limitelor zilnica, saptamanala si bisaptamanala
 * erau datate cu momentul evaluarii. Cum evaluarea rulea la fiecare pozitie primita,
 * la circa treisprezece secunde, fiecare recalculare producea o incalcare
 * aparent noua — si, prin urmare, o notificare noua. Rezultatul masurat: zeci de
 * notificari pe zi pentru una si aceeasi depasire.
 */
class ViolationIdentityTest {

    private val engine = RuleEngine561()
    private val luni = Instant.parse("2026-07-06T06:00:00Z")

    /** O singura perioada de condus, inca deschisa. */
    private fun conduceDe(ore: Long): List<Activity> =
        listOf(Activity("open", DriverStatus.DRIVING, luni, null))
            .also { require(ore > 0) }

    private fun after(ore: Long): Instant = luni.plus(Duration.ofHours(ore))

    // --------------------------------------------------------- limita zilnica

    @Test
    fun `momentul incalcarii zilnice este clipa depasirii, nu a evaluarii`() {
        val activitati = conduceDe(12)
        val state = engine.evaluate(activitati, CarriedOverHours.NONE, after(12))

        val v = state.violations.first { it.type == ViolationType.DAILY_DRIVING }

        // Limita aplicabila e de 10 ore, cu extensie disponibila.
        assertEquals(after(10), v.occurredAt)
    }

    @Test
    fun `aceeasi incalcare evaluata mai tarziu pastreaza acelasi moment`() {
        val activitati = conduceDe(12)

        val laOra12 = engine.evaluate(activitati, CarriedOverHours.NONE, after(12))
            .violations.first { it.type == ViolationType.DAILY_DRIVING }
        val laOra13 = engine.evaluate(activitati, CarriedOverHours.NONE, after(13))
            .violations.first { it.type == ViolationType.DAILY_DRIVING }
        val laOra14 = engine.evaluate(activitati, CarriedOverHours.NONE, after(14))
            .violations.first { it.type == ViolationType.DAILY_DRIVING }

        assertEquals(laOra12.occurredAt, laOra13.occurredAt)
        assertEquals(laOra13.occurredAt, laOra14.occurredAt)
    }

    @Test
    fun `evaluari succesive produc aceeasi cheie de avertizare`() {
        val activitati = conduceDe(12)

        fun cheiLa(ore: Long): Set<String> =
            WarningEvaluator.evaluate(engine.evaluate(activitati, CarriedOverHours.NONE, after(ore)))
                .filterIsInstance<DriverWarning.LimitExceeded>()
                .map { it.key }
                .toSet()

        val prima = cheiLa(12)
        assertTrue("trebuie sa existe o incalcare", prima.isNotEmpty())

        // La treisprezece secunde distanta, exact ritmul real de evaluare
        assertEquals(prima, cheiLa(12))
        assertEquals(prima, cheiLa(13))
        assertEquals(prima, cheiLa(20))
    }

    // ----------------------------------------------------- limita saptamanala

    @Test
    fun `momentul incalcarii saptamanale tine cont de orele declarate`() {
        val activitati = conduceDe(10)
        val carried = CarriedOverHours(currentWeek = Duration.ofHours(50), declared = true)

        val v = engine.evaluate(activitati, carried, after(10))
            .violations.first { it.type == ViolationType.WEEKLY_DRIVING }

        // 50 de ore erau deja consumate; limita de 56 se atinge dupa alte 6 ore de condus.
        assertEquals(after(6), v.occurredAt)
    }

    @Test
    fun `incalcarea saptamanala isi pastreaza momentul la reevaluare`() {
        val activitati = conduceDe(10)
        val carried = CarriedOverHours(currentWeek = Duration.ofHours(50), declared = true)

        val a = engine.evaluate(activitati, carried, after(10))
            .violations.first { it.type == ViolationType.WEEKLY_DRIVING }
        val b = engine.evaluate(activitati, carried, after(15))
            .violations.first { it.type == ViolationType.WEEKLY_DRIVING }

        assertEquals(a.occurredAt, b.occurredAt)
    }

    // ------------------------------------------------------ anomalia de date

    @Test
    fun `o zi de conducere de peste douazeci si patru de ore este semnalata ca anomalie`() {
        val activitati = conduceDe(30)

        val normal = engine.evaluate(activitati, CarriedOverHours.NONE, after(8))
        val absurd = engine.evaluate(activitati, CarriedOverHours.NONE, after(30))

        assertFalse(normal.dailyFiguresImplausible)
        assertTrue(absurd.dailyFiguresImplausible)
    }

    @Test
    fun `analizorul nu citeste ceasul sistemului`() {
        // Aceleasi intrari, acelasi rezultat — conditia care face testarea posibila.
        val activitati = conduceDe(12)
        val a = DrivingLimitsAnalyzer.analyze(activitati, CarriedOverHours.NONE, after(12))
        val b = DrivingLimitsAnalyzer.analyze(activitati, CarriedOverHours.NONE, after(12))

        assertEquals(a.violations.map { it.occurredAt }, b.violations.map { it.occurredAt })
        assertEquals(a.dailyDriving, b.dailyDriving)
    }
}
