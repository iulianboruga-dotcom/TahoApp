package ro.upt.tahoapp.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ro.upt.tahoapp.domain.model.Activity
import ro.upt.tahoapp.domain.model.CarriedOverHours
import ro.upt.tahoapp.domain.model.DriverStatus
import ro.upt.tahoapp.domain.model.ViolationType
import ro.upt.tahoapp.domain.rules.DrivingLimitsAnalyzer
import java.time.Duration
import java.time.Instant

/**
 * Acopera scenariile ST6, ST7 si ST10 din specificatia cerintelor.
 */
class DrivingLimitsAnalyzerTest {

    /** Luni, 6 iulie 2026, ora 06:00 UTC. Saptamana incepe la 00:00 in aceeasi zi. */
    private val luni = Instant.parse("2026-07-06T06:00:00Z")

    private class Timeline(private var cursor: Instant) {
        val activities = mutableListOf<Activity>()

        fun add(status: DriverStatus, minutes: Long): Timeline {
            val end = cursor.plus(Duration.ofMinutes(minutes))
            activities += Activity("a${activities.size}", status, cursor, end)
            cursor = end
            return this
        }

        fun drive(hours: Long) = add(DriverStatus.DRIVING, hours * 60)
        fun driveMin(minutes: Long) = add(DriverStatus.DRIVING, minutes)
        fun rest(hours: Long) = add(DriverStatus.REST, hours * 60)
        fun restMin(minutes: Long) = add(DriverStatus.REST, minutes)

        val now: Instant get() = cursor
    }

    private fun timeline(from: Instant = luni) = Timeline(from)

    private fun analyze(t: Timeline, carried: CarriedOverHours = CarriedOverHours.NONE) =
        DrivingLimitsAnalyzer.analyze(t.activities, carried, t.now)

    // ------------------------------------------- perioada de conducere zilnica

    @Test
    fun `repausul de unsprezece ore incheie ziua de conducere`() {
        val t = timeline().drive(8).rest(11).drive(3)

        val result = analyze(t)

        assertEquals(2, result.dailyPeriods.size)
        assertEquals(Duration.ofHours(8), result.dailyPeriods[0].driving)
        assertEquals(Duration.ofHours(3), result.currentDaily?.driving)
    }

    @Test
    fun `repausul redus de noua ore incheie de asemenea ziua`() {
        val t = timeline().drive(8).rest(9).drive(3)

        assertEquals(2, analyze(t).dailyPeriods.size)
    }

    @Test
    fun `un repaus de opt ore nu incheie ziua de conducere`() {
        val t = timeline().drive(5).rest(8).drive(3)

        val result = analyze(t)

        assertEquals(1, result.dailyPeriods.size)
        assertEquals(Duration.ofHours(8), result.currentDaily?.driving)
    }

    @Test
    fun `ziua de conducere nu se reseteaza la miezul noptii`() {
        // Cursa de noapte: pleaca marti la 22:00, ajunge miercuri la 04:00.
        val t = timeline(Instant.parse("2026-07-07T22:00:00Z")).drive(6)

        val result = analyze(t)

        assertEquals(1, result.dailyPeriods.size)
        assertEquals(Duration.ofHours(6), result.currentDaily?.driving)
    }

    @Test
    fun `in timpul repausului zilnic nu exista perioada deschisa`() {
        val t = timeline().drive(8).rest(11)

        assertNull(analyze(t).currentDaily)
    }

    // ------------------------------------------------ ST7: extensiile la 10 ore

    @Test
    fun `limita zilnica este zece ore cat timp exista extensii disponibile`() {
        val t = timeline().drive(9)

        val result = analyze(t)

        assertEquals(Duration.ofHours(10), result.dailyLimit)
        assertEquals(2, result.extensionsRemaining)
        assertFalse(result.currentDaily!!.exceeded)
    }

    @Test
    fun `o zi peste noua ore consuma o extensie`() {
        val t = timeline().driveMin(570).rest(11).drive(4)   // 9h30 apoi 4h

        val result = analyze(t)

        assertEquals(1, result.extensionsUsedThisWeek)
        assertTrue(result.dailyPeriods[0].usedExtension)
    }

    @Test
    fun `dupa doua extensii limita zilnica revine la noua ore`() {
        val t = timeline()
            .driveMin(570).rest(11)   // prima zi extinsa
            .driveMin(570).rest(11)   // a doua zi extinsa
            .drive(2)                 // a treia zi

        val result = analyze(t)

        assertEquals(2, result.extensionsUsedThisWeek)
        assertEquals(0, result.extensionsRemaining)
        assertEquals(Duration.ofHours(9), result.dailyLimit)
    }

    @Test
    fun `a treia zi peste noua ore este incalcare`() {
        val t = timeline()
            .driveMin(570).rest(11)
            .driveMin(570).rest(11)
            .driveMin(570)            // a treia zi de 9h30, fara extensie disponibila

        val result = analyze(t)

        val incalcari = result.violations.filter { it.type == ViolationType.DAILY_DRIVING }
        assertEquals(1, incalcari.size)
        assertEquals(Duration.ofMinutes(30), incalcari.first().exceededBy)
    }

    @Test
    fun `extensiile se reseteaza la inceputul saptamanii urmatoare`() {
        // Doua zile extinse sambata si duminica, apoi repaus lung si o zi noua luni.
        val t = timeline(Instant.parse("2026-07-11T06:00:00Z"))  // sambata
            .driveMin(570).rest(11)
            .driveMin(570).rest(24)   // repausul se incheie luni, in saptamana noua
            .drive(3)

        val result = analyze(t)

        assertEquals(0, result.extensionsUsedThisWeek)
        assertEquals(2, result.extensionsRemaining)
        assertEquals(Duration.ofHours(10), result.dailyLimit)
    }

    // --------------------------------------------- ST6: saptamana calendaristica

    @Test
    fun `totalul saptamanal insumeaza conducerea din saptamana curenta`() {
        val t = timeline().drive(8).rest(11).drive(7)

        assertEquals(Duration.ofHours(15), analyze(t).weeklyDriving)
    }

    @Test
    fun `conducerea din saptamana precedenta nu intra in totalul saptamanal`() {
        // Vineri saptamana trecuta, apoi luni saptamana aceasta.
        val t = timeline(Instant.parse("2026-07-03T06:00:00Z"))
            .drive(8)
            .rest(72)          // trei zile de repaus, trece granita de luni
            .drive(5)

        val result = analyze(t)

        assertEquals(Duration.ofHours(5), result.weeklyDriving)
        assertEquals(Duration.ofHours(13), result.biweeklyDriving)
    }

    // -------------------------------------- ST10: limita bisaptamanala restrange

    @Test
    fun `patruzeci de ore saptamana trecuta lasa cincizeci disponibile`() {
        val t = timeline().driveMin(1)   // practic nimic condus saptamana aceasta
        val carried = CarriedOverHours(
            currentWeek = Duration.ZERO,
            previousWeek = Duration.ofHours(40),
            declared = true
        )

        val result = analyze(t, carried)

        // Limita saptamanala ar permite 56 de ore
        assertTrue(result.remainingWeekly > Duration.ofHours(55))
        // dar cea bisaptamanala taie la 50
        assertEquals(
            Duration.ofHours(50).minusMinutes(1),
            result.remainingBiweekly
        )
    }

    @Test
    fun `orele declarate manual intra in totalul saptamanal`() {
        val t = timeline().drive(10)
        val carried = CarriedOverHours(
            currentWeek = Duration.ofHours(12),
            previousWeek = Duration.ofHours(20),
            declared = true
        )

        val result = analyze(t, carried)

        assertEquals(Duration.ofHours(22), result.weeklyDriving)
        assertEquals(Duration.ofHours(42), result.biweeklyDriving)
    }

    // ----------------------------------------------------------- depasiri

    @Test
    fun `depasirea limitei saptamanale produce o incalcare`() {
        val t = timeline().driveMin(1)
        val carried = CarriedOverHours(currentWeek = Duration.ofHours(57), declared = true)

        val incalcari = analyze(t, carried).violations
            .filter { it.type == ViolationType.WEEKLY_DRIVING }

        assertEquals(1, incalcari.size)
    }

    @Test
    fun `depasirea limitei bisaptamanale produce o incalcare`() {
        val t = timeline().driveMin(1)
        val carried = CarriedOverHours(
            currentWeek = Duration.ofHours(50),
            previousWeek = Duration.ofHours(41),
            declared = true
        )

        val incalcari = analyze(t, carried).violations
            .filter { it.type == ViolationType.BIWEEKLY_DRIVING }

        assertEquals(1, incalcari.size)
    }
}
