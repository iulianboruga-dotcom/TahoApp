package ro.upt.tahoapp.export

import ro.upt.tahoapp.domain.sprint.DistanceMark
import ro.upt.tahoapp.domain.sprint.SpeedMark
import ro.upt.tahoapp.domain.sprint.SprintMode
import ro.upt.tahoapp.domain.sprint.SprintResult
import ro.upt.tahoapp.domain.sprint.SprintTimer
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneId

/**
 * Istoricul curselor de acceleratie si franare, ca CSV — acelasi fisier serveste
 * si la pastrarea istoricului in aplicatie, si la export (`TahoApp-sprint.csv`).
 *
 * Un rand pe cursa; campurile neatinse raman goale. Timpii in secunde, cu doua
 * zecimale; vitezele in km/h; distantele in metri.
 */
object SprintCsv {

    data class Record(val vehicle: String, val result: SprintResult)

    private val SPEED_COLS = SprintTimer.SPEED_MARKS_KMH.map { "0-${it}_s" }
    private val DIST_COLS = SprintTimer.DISTANCE_MARKS_M.flatMap { listOf("${it}m_s", "${it}m_kmh") }

    val HEADER: String = (
        listOf("data", "vehicul", "tip") + SPEED_COLS + DIST_COLS +
            listOf("franare_100-0_s", "franare_100-0_m", "viteza_max_kmh", "pornire_senzor", "gps_hz", "inceput_ms")
        ).joinToString(",")

    private const val ACCEL = "acceleratie"
    private const val BRAKE = "franare"

    /** Vehiculul fara virgule si ghilimele, ca sa nu strice randul. */
    fun cleanVehicle(v: String): String = v.replace(Regex("[,\"\\r\\n]"), " ").trim().ifEmpty { "-" }

    fun row(r: Record, zone: ZoneId): String {
        val res = r.result
        fun n(x: Double?, d: Int = 2) = x?.let { CsvFormat.num(it, d) } ?: ""
        val cells = mutableListOf(
            CsvFormat.timestamp(Instant.ofEpochMilli(res.startMillis), zone),
            cleanVehicle(r.vehicle),
            if (res.mode == SprintMode.ACCELERATION) ACCEL else BRAKE
        )
        SprintTimer.SPEED_MARKS_KMH.forEach { cells += n(res.timeTo(it)) }
        SprintTimer.DISTANCE_MARKS_M.forEach { m ->
            val d = res.distance(m)
            cells += n(d?.seconds); cells += n(d?.speedKmh, 1)
        }
        cells += n(res.brakeSeconds)
        cells += n(res.brakeDistanceM, 1)
        cells += n(res.maxSpeedKmh, 1)
        cells += if (res.launchFromSensor) "da" else "nu"
        cells += n(res.gpsHz, 1)
        cells += res.startMillis.toString()
        return cells.joinToString(",")
    }

    /** Randurile unui fisier; cele care nu se pot citi se sar. */
    fun parse(lines: List<String>): List<Record> {
        val body = lines.map { it.removePrefix(CsvFormat.BOM).trimEnd('\r') }.filter { it.isNotBlank() }
        if (body.isEmpty()) return emptyList()
        val header = body.first().split(',')
        val idx = header.withIndex().associate { it.value to it.index }
        return body.drop(1).mapNotNull { line -> runCatching { parseRow(line.split(','), idx) }.getOrNull() }
    }

    private fun parseRow(c: List<String>, idx: Map<String, Int>): Record? {
        fun s(name: String) = idx[name]?.let { c.getOrNull(it) }?.takeIf { it.isNotEmpty() }
        fun d(name: String) = s(name)?.toDoubleOrNull()
        val start = s("inceput_ms")?.toLongOrNull()
            ?: s("data")?.let { OffsetDateTime.parse(it).toInstant().toEpochMilli() }
            ?: return null
        val mode = when (s("tip")) { ACCEL -> SprintMode.ACCELERATION; BRAKE -> SprintMode.BRAKING; else -> return null }
        val speeds = SprintTimer.SPEED_MARKS_KMH.mapNotNull { k -> d("0-${k}_s")?.let { SpeedMark(k, it) } }
        val dists = SprintTimer.DISTANCE_MARKS_M.mapNotNull { m ->
            val t = d("${m}m_s") ?: return@mapNotNull null
            DistanceMark(m, t, d("${m}m_kmh") ?: 0.0)
        }
        return Record(
            vehicle = s("vehicul") ?: "-",
            result = SprintResult(
                mode = mode,
                startMillis = start,
                speedMarks = speeds,
                distanceMarks = dists,
                brakeSeconds = d("franare_100-0_s"),
                brakeDistanceM = d("franare_100-0_m"),
                maxSpeedKmh = d("viteza_max_kmh") ?: 0.0,
                launchFromSensor = s("pornire_senzor") == "da",
                gpsHz = d("gps_hz") ?: 0.0
            )
        )
    }
}
