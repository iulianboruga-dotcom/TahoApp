package ro.upt.tahoapp.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import ro.upt.tahoapp.domain.sprint.DistanceMark
import ro.upt.tahoapp.domain.sprint.SpeedMark
import ro.upt.tahoapp.domain.sprint.SprintMode
import ro.upt.tahoapp.domain.sprint.SprintResult
import ro.upt.tahoapp.export.SprintCsv
import java.time.ZoneId

class SprintCsvTest {

    private val zone = ZoneId.of("Atlantic/Canary")

    private val accel = SprintCsv.Record(
        "600",
        SprintResult(
            SprintMode.ACCELERATION, 1_798_400_000_000L,
            listOf(SpeedMark(30, 1.12), SpeedMark(60, 2.51), SpeedMark(100, 4.38)),
            listOf(DistanceMark(100, 5.2, 121.3)),
            null, null, 135.4, true, 1.0
        )
    )

    @Test
    fun `scris si recitit da aceleasi valori`() {
        val back = SprintCsv.parse(listOf(SprintCsv.HEADER, SprintCsv.row(accel, zone))).single()
        assertEquals("600", back.vehicle)
        assertEquals(4.38, back.result.timeTo(100)!!, 1e-9)
        assertEquals(2.51, back.result.timeTo(60)!!, 1e-9)
        assertEquals(null, back.result.timeTo(80))
        assertEquals(121.3, back.result.distance(100)!!.speedKmh, 1e-9)
        assertEquals(accel.result.startMillis, back.result.startMillis)
        assertTrue(back.result.launchFromSensor)
    }

    @Test
    fun `franarea se pastreaza`() {
        val r = SprintCsv.Record("Camion", SprintResult(SprintMode.BRAKING, 1_798_400_000_000L, emptyList(), emptyList(), 4.21, 61.5, 104.0, false, 1.0))
        val back = SprintCsv.parse(listOf(SprintCsv.HEADER, SprintCsv.row(r, zone))).single().result
        assertEquals(SprintMode.BRAKING, back.mode)
        assertEquals(4.21, back.brakeSeconds!!, 1e-9)
        assertEquals(61.5, back.brakeDistanceM!!, 1e-9)
    }

    @Test
    fun `randul are cate coloane are antetul, iar virgula din vehicul dispare`() {
        val row = SprintCsv.row(accel.copy(vehicle = "Hornet, 600"), zone)
        assertEquals(SprintCsv.HEADER.split(',').size, row.split(',').size)
        assertEquals("Hornet  600", row.split(',')[1])
    }

    @Test
    fun `randurile stricate se sar`() {
        val recs = SprintCsv.parse(listOf(SprintCsv.HEADER, "gunoi", SprintCsv.row(accel, zone)))
        assertEquals(1, recs.size)
    }
}
