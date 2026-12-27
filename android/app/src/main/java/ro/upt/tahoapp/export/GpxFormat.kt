package ro.upt.tahoapp.export

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Traseele zilnice ca GPX 1.1, pentru gpx.studio, Google Earth, Komoot si alte
 * aplicatii de harti.
 *
 * Pozitiile se rarefiaza la cel mult una la [intervalS] secunde (implicit 5), ca
 * fisierele sa ramana mici: o zi la 1 Hz are ~50.000 de pozitii. Cele mai
 * imprecise de [MAX_ACCURACY_M] se lasa deoparte. O pauza mai lunga de
 * [gapS] incepe un segment nou, ca harta sa nu traseze linii drepte peste
 * golurile de semnal.
 */
object GpxFormat {

    const val DEFAULT_INTERVAL_S = 5
    const val MIN_INTERVAL_S = 1
    const val MAX_INTERVAL_S = 3600
    const val MAX_ACCURACY_M = 25.0
    /** Pauza minima care rupe traseul in segmente. */
    const val MIN_GAP_S = 180

    data class Point(val timeUtc: Long, val lat: Double, val lon: Double, val altitude: Double?, val accuracyM: Double)

    private val TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.ROOT).withZone(ZoneOffset.UTC)

    fun clampInterval(seconds: Int): Int = seconds.coerceIn(MIN_INTERVAL_S, MAX_INTERVAL_S)

    fun fileName(day: LocalDate): String = "TahoApp-traseu-zi-$day.gpx"

    /** Pauza care rupe traseul: cel putin [MIN_GAP_S], si de trei ori intervalul. */
    fun gapS(intervalS: Int): Int = maxOf(MIN_GAP_S, 3 * intervalS)

    /**
     * Pozitiile pastrate, impartite pe segmente. Se pastreaza prima pozitie
     * precisa din fiecare interval de [intervalS] secunde.
     */
    fun segments(points: List<Point>, intervalS: Int): List<List<Point>> {
        val step = clampInterval(intervalS) * 1000L
        val gap = gapS(intervalS) * 1000L
        val result = mutableListOf<MutableList<Point>>()
        var lastKept: Point? = null
        for (p in points.sortedBy { it.timeUtc }) {
            if (p.accuracyM > MAX_ACCURACY_M) continue
            val prev = lastKept
            if (prev != null && p.timeUtc - prev.timeUtc < step) continue
            if (prev == null || p.timeUtc - prev.timeUtc > gap) result += mutableListOf<Point>()
            result.last() += p
            lastKept = p
        }
        return result
    }

    fun build(name: String, segments: List<List<Point>>): String {
        val sb = StringBuilder()
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        sb.append("<gpx version=\"1.1\" creator=\"TahoApp\" xmlns=\"http://www.topografix.com/GPX/1/1\">\n")
        sb.append("<trk><name>").append(escape(name)).append("</name>\n")
        for (seg in segments) {
            if (seg.isEmpty()) continue
            sb.append("<trkseg>\n")
            for (p in seg) sb.append(point(p)).append('\n')
            sb.append("</trkseg>\n")
        }
        sb.append("</trk>\n</gpx>\n")
        return sb.toString()
    }

    fun point(p: Point): String {
        val ele = p.altitude?.let { String.format(Locale.ROOT, "<ele>%.1f</ele>", it) } ?: ""
        return String.format(Locale.ROOT, "<trkpt lat=\"%.6f\" lon=\"%.6f\">", p.lat, p.lon) +
            ele + "<time>" + TIME.format(Instant.ofEpochMilli(p.timeUtc)) + "</time></trkpt>"
    }

    private fun escape(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
}
