package ro.upt.tahoapp.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import ro.upt.tahoapp.export.GpxFormat
import java.time.Instant
import java.time.LocalDate

class GpxFormatTest {

    private val t0 = Instant.parse("2026-12-24T06:00:00Z").toEpochMilli()
    private fun p(s: Int, acc: Double = 5.0) = GpxFormat.Point(t0 + s * 1000L, 28.39 + s * 1e-5, -16.5, 420.0, acc)

    @Test
    fun `pozitiile la 1 Hz se rarefiaza la intervalul cerut`() {
        val segs = GpxFormat.segments((0 until 60).map { p(it) }, 5)
        assertEquals(1, segs.size)
        assertEquals(12, segs[0].size)
        assertEquals(listOf(0, 5, 10), segs[0].take(3).map { ((it.timeUtc - t0) / 1000).toInt() })
    }

    @Test
    fun `pozitiile imprecise se lasa deoparte`() {
        val segs = GpxFormat.segments(listOf(p(0), p(5, acc = 40.0), p(6)), 5)
        assertEquals(listOf(0, 6), segs[0].map { ((it.timeUtc - t0) / 1000).toInt() })
    }

    @Test
    fun `o pauza lunga incepe un segment nou`() {
        val segs = GpxFormat.segments((0 until 30).map { p(it) } + (400 until 430).map { p(it) }, 5)
        assertEquals(2, segs.size)
    }

    @Test
    fun `pauza care rupe traseul creste cu intervalul`() {
        assertEquals(180, GpxFormat.gapS(5))
        assertEquals(900, GpxFormat.gapS(300))
    }

    @Test
    fun `punctul are coordonate cu punct zecimal si ora UTC`() {
        assertEquals(
            "<trkpt lat=\"28.390000\" lon=\"-16.500000\"><ele>420.0</ele><time>2026-12-24T06:00:00Z</time></trkpt>",
            GpxFormat.point(p(0))
        )
    }

    @Test
    fun `fisierul e GPX 1_1 valid ca structura`() {
        val xml = GpxFormat.build("Ziua <24>", GpxFormat.segments((0 until 20).map { p(it) }, 5))
        assertTrue(xml.startsWith("<?xml"))
        assertTrue(xml.contains("<name>Ziua &lt;24&gt;</name>"))
        assertEquals(xml.split("<trkseg>").size - 1, xml.split("</trkseg>").size - 1)
        assertEquals("TahoApp-traseu-zi-2026-12-24.gpx", GpxFormat.fileName(LocalDate.of(2026, 12, 24)))
    }

    @Test
    fun `intervalul se limiteaza`() {
        assertEquals(1, GpxFormat.clampInterval(0))
        assertEquals(3600, GpxFormat.clampInterval(99999))
    }
}
