package ro.upt.tahoapp.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import ro.upt.tahoapp.domain.rules.CalendarWeek
import ro.upt.tahoapp.export.CsvFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Verifica formatul international al fisierelor exportate.
 *
 * Fusul de test este cel al Insulelor Canare: UTC+1 vara, UTC+0 iarna. Iarna e
 * cazul care strica formatarile naive — decalajul zero se scrie usor `Z`.
 */
class CsvFormatTest {

    private val canare = ZoneId.of("Atlantic/Canary")

    @Test
    fun `momentul de vara se scrie cu fusul +01-00`() {
        val t = Instant.parse("2026-09-22T11:00:06Z")
        assertEquals("2026-09-22T12:00:06+01:00", CsvFormat.timestamp(t, canare))
    }

    @Test
    fun `momentul de iarna se scrie +00-00, nu Z`() {
        val t = Instant.parse("2026-12-01T08:30:00Z")
        assertEquals("2026-12-01T08:30:00+00:00", CsvFormat.timestamp(t, canare))
    }

    @Test
    fun `numerele folosesc punct zecimal`() {
        assertEquals("28.390953", CsvFormat.num(28.390953, 6))
        assertEquals("-16.505385", CsvFormat.num(-16.505385, 6))
        assertEquals("0.3", CsvFormat.num(0.3, 1))
    }

    @Test
    fun `un rand de pozitie are unsprezece coloane, fara virgula zecimala`() {
        val row = CsvFormat.pointRow(
            1, Instant.parse("2026-09-10T20:48:37Z").toEpochMilli(),
            28.390953, -16.505385, 0.0, 0.0, 18.0f, 513.8, -1f, "MAXIM", 87, canare
        )
        assertEquals("1,2026-09-10T21:48:37+01:00,28.390953,-16.505385,0.0,0.0,18.0,513.8,-1,MAXIM,87", row)
        assertEquals(11, row.split(",").size)
        assertEquals(11, CsvFormat.POINTS_HEADER.split(",").size)
    }

    @Test
    fun `un rand de activitate in curs`() {
        val row = CsvFormat.activityRow(
            3, "Condus", Instant.parse("2026-09-22T11:00:06Z"), null,
            65 * 60_000L + 30_000, 17_410.0, 92.0, 120, canare
        )
        assertEquals("3,Condus,2026-09-22T12:00:06+01:00,in curs,01:05:30,65,17.41,92.0,120", row)
        assertEquals(9, CsvFormat.ACTIVITIES_HEADER.split(",").size)
    }

    @Test
    fun `numele saptamanal poarta data de luni, in UTC`() {
        val week = CalendarWeek.containing(Instant.parse("2026-10-01T10:00:00Z"))
        assertEquals("TahoApp-jurnal-sapt-2026-09-28.csv", CsvFormat.weekFileName("jurnal", week))
    }

    @Test
    fun `numele zilnic poarta data locala`() {
        assertEquals(
            "TahoApp-pozitii-zi-2026-09-28.csv",
            CsvFormat.dayFileName("pozitii", LocalDate.of(2026, 9, 28))
        )
    }

    @Test
    fun `zilele locale acopera intervalul fara goluri si fara suprapuneri`() {
        val from = Instant.parse("2026-09-27T22:30:00Z").toEpochMilli()  // 23:30 local, 27.09
        val to = Instant.parse("2026-09-29T00:30:00Z").toEpochMilli()    // 01:30 local, 29.09
        val days = CsvFormat.localDays(from, to, canare)

        assertEquals(listOf(LocalDate.of(2026, 9, 27), LocalDate.of(2026, 9, 28), LocalDate.of(2026, 9, 29)), days.map { it.date })
        for (i in 1 until days.size) assertEquals(days[i - 1].toUtc, days[i].fromUtc)
        assertTrue(days.first().fromUtc <= from && days.last().toUtc > to)
        // Miezul noptii local in Tenerife, vara, este 23:00 UTC.
        assertEquals(Instant.parse("2026-09-27T23:00:00Z").toEpochMilli(), days[1].fromUtc)
    }

    @Test
    fun `ziua schimbarii orei are 25 de ore`() {
        // 25 octombrie 2026: ceasul se da inapoi in Canare.
        val t = Instant.parse("2026-10-25T12:00:00Z").toEpochMilli()
        val day = CsvFormat.localDays(t, t, canare).single()
        assertEquals(25 * 3_600_000L, day.toUtc - day.fromUtc)
    }

    @Test
    fun `saptamanile acopera intervalul consecutiv`() {
        val w = CsvFormat.weeks(Instant.parse("2026-09-10T00:00:00Z"), Instant.parse("2026-10-03T00:00:00Z"))
        assertEquals(4, w.size)
        assertEquals(Instant.parse("2026-09-07T00:00:00Z"), w.first().start)
        for (i in 1 until w.size) assertEquals(w[i - 1].end, w[i].start)
    }

    @Test
    fun `senzorii opriti lasa campurile goale, nu zero`() {
        val row = CsvFormat.sensorRow(
            Instant.parse("2026-12-01T08:30:00Z").toEpochMilli(), 50,
            listOf(0.1, 0.2, 9.81, 0.01, 0.02, 0.03, 9.81, 9.7, 9.9), 0, listOf(null, null, null), canare
        )
        assertEquals("2026-12-01T08:30:00+00:00,50,0.1000,0.2000,9.8100,0.0100,0.0200,0.0300,9.8100,9.7000,9.9000,0,,,", row)
        assertEquals(15, CsvFormat.SENSORS_HEADER.split(",").size)
        assertEquals(15, row.split(",").size)
    }
}
