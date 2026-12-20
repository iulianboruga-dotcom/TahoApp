/**
 * Reluarea detectarii pe pozitiile inregistrate si compararea cu tahograful.
 *
 * Nu e cod al aplicatiei: ruleaza pe calculator, cu clasele din `domain/`.
 * Pentru fiecare zi de lucru compara minutele de condus detectate cu cele
 * de pe cartela tahografului, numai intre introducerea si scoaterea cartelei.
 *
 * Utilizare: vezi README.md din acest folder.
 */
import ro.upt.tahoapp.domain.detection.MinuteTracker
import ro.upt.tahoapp.domain.detection.SegmentTracker
import ro.upt.tahoapp.domain.model.DriverStatus
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

data class Pos(val t: Long, val lat: Double, val lon: Double, val speed: Double, val acc: Double)

/** Citeste un fisier de pozitii, in formatul vechi (`;`, ora locala fara fus) sau in cel nou. */
fun readPositions(file: File, legacyOffsetHours: Int): List<Pos> {
    val lines = file.readLines(Charsets.UTF_8)
    val header = lines.first().removePrefix("\uFEFF")
    val legacy = header.contains(';')
    val sep = if (legacy) ';' else ','
    val fmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
    return lines.drop(1).mapNotNull { line ->
        val f = line.split(sep)
        if (f.size < 7) return@mapNotNull null
        fun d(s: String) = (if (legacy) s.replace(',', '.') else s).toDoubleOrNull()
        val t = runCatching {
            if (legacy) LocalDateTime.parse(f[1], fmt).toInstant(ZoneOffset.ofHours(legacyOffsetHours)).toEpochMilli()
            else OffsetDateTime.parse(f[1]).toInstant().toEpochMilli()
        }.getOrNull() ?: return@mapNotNull null
        Pos(t, d(f[2]) ?: return@mapNotNull null, d(f[3]) ?: return@mapNotNull null,
            d(f[4]) ?: 0.0, d(f[6]) ?: 99.0)
    }.sortedBy { it.t }.distinctBy { it.t }
}

/** Minutele de condus (UTC) dintr-un sir de tranzitii. */
fun drivingMinutes(transitions: List<Pair<Long, DriverStatus>>, endT: Long): Set<Long> {
    val out = HashSet<Long>()
    var from: Long? = null
    for ((t, s) in transitions.sortedBy { it.first }) {
        if (s == DriverStatus.DRIVING) { if (from == null) from = t }
        else from?.let { f -> addRange(out, f, t); from = null }
    }
    from?.let { addRange(out, it, endT) }
    return out
}

fun addRange(out: MutableSet<Long>, from: Long, to: Long) {
    var m = from / 60_000
    // Un minut conteaza daca cel putin jumatate din el e condus.
    while (m * 60_000 + 30_000 <= to) { if (m * 60_000 + 30_000 >= from) out += m; m++ }
}

fun prop(name: String, def: Double) = System.getProperty(name)?.toDouble() ?: def

fun runMinute(p: List<Pos>): Set<Long> {
    val tr = MinuteTracker(
        speedThresholdKmh = prop("th", MinuteTracker.SPEED_THRESHOLD_KMH),
        minDisplacementM = prop("disp", MinuteTracker.MIN_DISPLACEMENT_M),
        strongDisplacementM = prop("strong", MinuteTracker.STRONG_DISPLACEMENT_M),
        maxAccuracyM = prop("acc", MinuteTracker.MAX_ACCURACY_M)
    ); val out = mutableListOf<Pair<Long, DriverStatus>>()
    var tick = p.first().t
    for (s in p) {
        while (tick + 30_000 <= s.t) { tick += 30_000; tr.onTick(tick).forEach { out += it.atMillis to it.newState } }
        tr.onSample(s.t, s.lat, s.lon, s.speed, s.acc)
    }
    tr.onTick(p.last().t + 600_000).forEach { out += it.atMillis to it.newState }
    return drivingMinutes(out, p.last().t)
}

fun runSegment(p: List<Pos>): Set<Long> {
    val tr = SegmentTracker(); val out = mutableListOf<Pair<Long, DriverStatus>>()
    var tick = p.first().t
    for (s in p) {
        while (tick + 30_000 <= s.t) { tick += 30_000; tr.onTick(tick)?.let { out += it.atMillis to it.newState } }
        if (s.acc <= 25.0) tr.onSample(s.t, s.speed)?.let { out += it.atMillis to it.newState }
    }
    return drivingMinutes(out, p.last().t)
}

/** Adevarul de pe tahograf: data -> (minut UTC al zilei -> activitate). */
fun readTruth(file: File): Map<LocalDate, Map<Int, String>> {
    val out = HashMap<LocalDate, HashMap<Int, String>>()
    file.readLines().drop(1).forEach { line ->
        val f = line.removePrefix("\uFEFF").split(',')
        if (f.size < 4) return@forEach
        val d = LocalDate.parse(f[0])
        fun mm(s: String) = s.substring(0, 2).toInt() * 60 + s.substring(3, 5).toInt()
        val a = mm(f[1]); var b = mm(f[2]); if (b < a) b += 1440
        val map = out.getOrPut(d) { HashMap() }
        val shift = System.getProperty("shift", "0").toInt()
        for (m in a until b) map[m + shift] = f[3]
    }
    return out
}

fun main(args: Array<String>) {
    // args: <fisier adevar> <fisiere pozitii...>
    val truth = readTruth(File(args[0]))
    val positions = args.drop(1).flatMap { readPositions(File(it), 1) }.sortedBy { it.t }.distinctBy { it.t }
    println("Pozitii: ${positions.size}, zile cu adevar: ${truth.size}")

    val results = mapOf("SegmentTracker (actual)" to runSegment(positions), "MinuteTracker (nou)" to runMinute(positions))
    val first = Instant.ofEpochMilli(positions.first().t).atZone(ZoneOffset.UTC).toLocalDate()
    val last = Instant.ofEpochMilli(positions.last().t).atZone(ZoneOffset.UTC).toLocalDate()

    for ((name, minutes) in results) {
        var tp = 0; var fp = 0; var fn = 0; var night = 0; var days = 0
        val perDay = StringBuilder()
        for ((day, map) in truth.toSortedMap()) {
            if (day.isBefore(first) || day.isAfter(last)) continue
            val active = map.filterValues { it == "CONDUS" || it == "MUNCA" }.keys
            if (active.isEmpty()) continue
            val s0 = active.min(); val s1 = active.max() + 1
            val base = day.atStartOfDay(ZoneOffset.UTC).toEpochSecond() / 60
            var dtp = 0; var dfp = 0; var dfn = 0
            for (m in s0 until s1) {
                val t = map[m] == "CONDUS"; val a = (base + m) in minutes
                if (t && a) dtp++ else if (a) dfp++ else if (t) dfn++
            }
            tp += dtp; fp += dfp; fn += dfn; days++
            perDay.append("  $day  prins $dtp  fals $dfp  ratat $dfn\n")
        }
        var d = first
        while (!d.isAfter(last)) {
            val base = d.atStartOfDay(ZoneOffset.UTC).toEpochSecond() / 60
            night += minutes.count { it - base in 0 until 210 || it - base in 1200 until 1440 }
            d = d.plusDays(1)
        }
        println("\n$name: $days zile, prins $tp, fals $fp, ratat $fn, condus fals noaptea $night")
        print(perDay)
    }
}
