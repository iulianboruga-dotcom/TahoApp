package ro.upt.tahoapp.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import ro.upt.tahoapp.export.RawRecordingFormat
import java.time.Instant
import java.time.ZoneId

class RawRecordingFormatTest {

    @Test
    fun `eticheta pierde diacriticele si spatiile`() {
        assertEquals("Ralanti-camion", RawRecordingFormat.sanitizeLabel("  Ralanti camion "))
        assertEquals("Autostrada", RawRecordingFormat.sanitizeLabel("Autostradă"))
        assertEquals("tst-ii", RawRecordingFormat.sanitizeLabel("țșț îi"))
    }

    @Test
    fun `eticheta pastreaza doar caractere sigure`() {
        assertEquals("600-ghiozdan", RawRecordingFormat.sanitizeLabel("600 / ghiozdan?"))
        assertEquals("a_b-c", RawRecordingFormat.sanitizeLabel("a_b---c"))
    }

    @Test
    fun `eticheta goala primeste un nume implicit`() {
        assertEquals("fara-eticheta", RawRecordingFormat.sanitizeLabel(""))
        assertEquals("fara-eticheta", RawRecordingFormat.sanitizeLabel("  ?!  "))
    }

    @Test
    fun `eticheta lunga se taie la 40 de caractere`() {
        val s = RawRecordingFormat.sanitizeLabel("x".repeat(100))
        assertEquals(40, s.length)
    }

    @Test
    fun `numele contine eticheta si ora locala a pornirii`() {
        val start = Instant.parse("2026-12-27T10:15:03.456Z")
        assertEquals(
            "TahoApp-brut-125-2026-12-27_10-15-03.csv",
            RawRecordingFormat.fileName("125", start, ZoneId.of("Atlantic/Canary"))
        )
        assertEquals(
            "TahoApp-brut-Ralanti-camion-2026-12-27_11-15-03.csv",
            RawRecordingFormat.fileName("Ralanti camion", start, ZoneId.of("Europe/Madrid"))
        )
    }

    @Test
    fun `randul are ora UTC cu milisecunde si punct zecimal`() {
        val wall = Instant.parse("2026-12-27T10:15:03.123Z").toEpochMilli()
        assertEquals(
            "2026-12-27T10:15:03.123+00:00,1.2346,acc,0.41230,-9.18110,3.00000",
            RawRecordingFormat.row(wall, 1.23456, RawRecordingFormat.ACC, 0.4123f, -9.1811f, 3f)
        )
    }

    @Test
    fun `antetul are sase coloane, ca fiecare rand`() {
        val row = RawRecordingFormat.row(0, 0.0, RawRecordingFormat.GYRO, 0f, 0f, 0f)
        assertEquals(6, RawRecordingFormat.HEADER.split(',').size)
        assertEquals(6, row.split(',').size)
    }

    @Test
    fun `durata se limiteaza`() {
        assertEquals(1, RawRecordingFormat.clampDuration(0))
        assertEquals(60, RawRecordingFormat.clampDuration(60))
        assertEquals(RawRecordingFormat.MAX_DURATION_S, RawRecordingFormat.clampDuration(100_000))
        assertTrue(RawRecordingFormat.DURATIONS_S.all { it <= RawRecordingFormat.MAX_DURATION_S })
    }

    @Test
    fun `frecventa realizata`() {
        assertEquals(400, RawRecordingFormat.rateHz(24_000, 60.0))
        assertEquals(0, RawRecordingFormat.rateHz(100, 0.0))
    }
}
