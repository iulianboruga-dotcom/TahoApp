package ro.upt.tahoapp.domain.context

import ro.upt.tahoapp.domain.detection.MinuteTracker
import ro.upt.tahoapp.domain.model.DriverStatus

/**
 * Ziua povestita: unde ai stat, cu ce te-ai deplasat, de unde pana unde.
 *
 * ```
 * 06:40–06:50  Moto 600 · Acasa → Almacen Central · 8,2 km
 * 06:52–07:30  Almacen Central · Munca 30 min, Disponibil 8 min
 * 07:30–08:05  Camion 3959MRH · Almacen Central → Fabrica · 31 km
 * ```
 *
 * Se construieste la cerere, din datele deja salvate — pozitiile, rotatia pe
 * secunda, locurile salvate, alegerile de vehicul si perioadele din jurnal —,
 * deci nu adauga nimic in jurnalul tahografului.
 *
 * Fiecare minut al zilei este **in miscare**, **pe loc** sau **fara semnal**:
 *
 * - in miscare: centrul pozitiilor lui se muta cel putin [MOVE_M_PER_MIN] pana la
 *   minutul urmator cu pozitii, sau [SLOW_M_PER_MIN] cu o viteza raportata peste
 *   [SLOW_SPEED_KMH];
 * - vehiculul minutului: motocicleta daca rotatia nu scade niciodata (aceeasi
 *   regula ca in [MinuteTracker]), altfel camion; necunoscut fara giroscop.
 *
 * Opririle mai scurte de [MIN_STAY_MIN] minute (semafoare, manevre) raman in
 * cursa; „miscarile” mai scurte de [MIN_TRIP_MIN] minute intre doua opriri sunt
 * zgomot GPS. Golurile de semnal mai lungi de [MIN_GAP_MIN] minute apar ca atare.
 */
object DayTimeline {

    data class Point(val t: Long, val lat: Double, val lon: Double, val speedKmh: Double, val accuracyM: Double)
    data class Rotation(val t: Long, val radS: Double)
    data class Mark(val t: Long, val kind: VehicleKind, val label: String, val odometerKm: Int?)
    /**
     * Vehiculul confirmat de sofer pentru cursa care contine momentul [t]
     * (mijlocul cursei, cand a fost confirmata). Bate orice deducere.
     */
    data class Confirmation(val t: Long, val kind: VehicleKind, val label: String)
    data class Period(val start: Long, val end: Long, val status: DriverStatus)

    enum class VehicleKind { MOTO, TRUCK, CAR, UNKNOWN }

    sealed interface Segment {
        val start: Long
        val end: Long
    }

    data class Stay(
        override val start: Long,
        override val end: Long,
        val place: PlaceRef?,
        val lat: Double,
        val lon: Double,
        /** Milisecunde petrecute in fiecare stare, din jurnal. */
        val activity: Map<DriverStatus, Long>
    ) : Segment

    data class Trip(
        override val start: Long,
        override val end: Long,
        val vehicle: VehicleKind,
        val label: String?,
        val odometerKm: Int?,
        val from: PlaceRef?,
        val to: PlaceRef?,
        val distanceKm: Double,
        val maxSpeedKmh: Double,
        /** Cat de sigura e deducerea vehiculului, 0–100; 100 cand e confirmat. */
        val score: Int = 0,
        /** Vehiculul a fost ales de sofer (confirmare sau butonul din notificare). */
        val confirmed: Boolean = false,
        /** Partea minutelor cu rotatie de motocicleta, 0–1; null fara giroscop. */
        val motoShare: Double? = null
    ) : Segment

    data class NoSignal(override val start: Long, override val end: Long) : Segment

    const val MOVE_M_PER_MIN = 60.0
    const val SLOW_M_PER_MIN = 30.0
    const val SLOW_SPEED_KMH = 10.0
    const val MIN_STAY_MIN = 3
    const val MIN_TRIP_MIN = 2
    const val MIN_GAP_MIN = 10
    /** O „cursa” mai scurta de 200 m e zgomot GPS sau mutarea in aceeasi curte. */
    const val MIN_TRIP_KM = 0.2
    const val MAX_ACCURACY_M = 50.0
    const val PLACE_RADIUS_M = 200.0
    /** O alegere de motocicleta conteaza pentru cursa care incepe cel mult atat dupa ea. */
    const val MOTO_MARK_LEAD_MS = 15 * 60_000L
    /** Matricula camionului e luata din ultima alegere din urma cu cel mult atat. */
    const val TRUCK_MARK_MAX_AGE_MS = 18 * 3_600_000L

    private const val MIN = 60_000L
    private enum class S { MOVING, STILL, NODATA }

    fun build(
        dayStart: Long,
        dayEnd: Long,
        points: List<Point>,
        rotation: List<Rotation>,
        places: List<PlaceRef>,
        marks: List<Mark>,
        periods: List<Period>,
        confirmations: List<Confirmation> = emptyList()
    ): List<Segment> {
        val n = ((dayEnd - dayStart) / MIN).toInt()
        if (n <= 0) return emptyList()
        val good = points.filter { it.accuracyM <= MAX_ACCURACY_M && it.t in dayStart until dayEnd }.sortedBy { it.t }
        if (good.isEmpty()) return emptyList()

        // ------------------------------------------------ centrul si viteza pe minut
        val sumLat = DoubleArray(n); val sumLon = DoubleArray(n); val cnt = IntArray(n); val vmax = DoubleArray(n)
        for (p in good) {
            val i = ((p.t - dayStart) / MIN).toInt()
            sumLat[i] += p.lat; sumLon[i] += p.lon; cnt[i]++
            if (p.accuracyM <= 25.0) vmax[i] = maxOf(vmax[i], p.speedKmh)
        }
        fun lat(i: Int) = sumLat[i] / cnt[i]
        fun lon(i: Int) = sumLon[i] / cnt[i]

        val state = Array(n) { S.NODATA }
        val withData = (0 until n).filter { cnt[it] > 0 }
        for ((k, i) in withData.withIndex()) {
            val j = withData.getOrNull(k + 1)
            val prev = withData.getOrNull(k - 1)
            val (a, b) = when {
                j != null && j - i <= 3 -> i to j
                prev != null && i - prev <= 3 -> prev to i
                else -> null to null
            }
            state[i] = if (a == null || b == null) S.STILL else {
                val perMin = PlaceMatcher.distanceM(lat(a), lon(a), lat(b), lon(b)) / (b - a)
                if (perMin >= MOVE_M_PER_MIN || (vmax[i] >= SLOW_SPEED_KMH && perMin >= SLOW_M_PER_MIN)) S.MOVING else S.STILL
            }
        }

        // ------------------------------------------------ vehiculul pe minut
        val rot = Array(n) { ArrayList<Double>(0) }
        for (r in rotation) if (r.t in dayStart until dayEnd) rot[((r.t - dayStart) / MIN).toInt()].add(r.radS)
        val kind = Array(n) { i ->
            val v = rot[i]
            if (v.size < MinuteTracker.STILL_MIN_SECONDS) VehicleKind.UNKNOWN
            else if (v.sorted()[v.size / 10] >= MinuteTracker.MOTO_P10_RAD_S) VehicleKind.MOTO
            else VehicleKind.TRUCK
        }

        // Giroscopul nemiscat bate GPS-ul: un salt de pozitie cu telefonul pe masa nu e o cursa.
        for (k in 0 until n) {
            val v = rot[k]
            if (state[k] == S.MOVING && v.size >= MinuteTracker.STILL_MIN_SECONDS &&
                v.count { it >= MinuteTracker.STILL_GYRO_RAD_S } * 10 <= v.size
            ) state[k] = S.STILL
        }

        // ------------------------------------------------ netezirea
        val first = withData.first(); val last = withData.last()
        fillShort(state, first, last, S.NODATA, MIN_GAP_MIN)
        fillShort(state, first, last, S.STILL, MIN_STAY_MIN, onlyBetween = S.MOVING)
        fillShort(state, first, last, S.MOVING, MIN_TRIP_MIN, onlyBetween = S.STILL)

        // ------------------------------------------------ segmentele
        val runs = mutableListOf<Triple<S, Int, Int>>() // stare, primul minut, dupa ultimul
        var i = first
        while (i <= last) {
            var j = i
            while (j <= last && state[j] == state[i]) j++
            runs += Triple(state[i], i, j)
            i = j
        }

        val out = mutableListOf<Segment>()
        for ((s, a, b) in runs) {
            val t0 = dayStart + a * MIN
            val t1 = dayStart + b * MIN
            out += when (s) {
                S.NODATA -> NoSignal(t0, t1)
                S.STILL -> stay(t0, t1, good, places, periods)
                S.MOVING -> trip(t0, t1, a, b, kind, good, marks)
            }
        }
        // Cursele de sub [MIN_TRIP_KM] sunt zgomot: devin opriri, iar opririle vecine se unesc.
        val merged = mutableListOf<Segment>()
        for (seg in out) {
            val asStay = if (seg is Trip && seg.distanceKm < MIN_TRIP_KM) stay(seg.start, seg.end, good, places, periods) else seg
            val prev = merged.lastOrNull()
            if (asStay is Stay && prev is Stay) {
                merged[merged.lastIndex] = stay(prev.start, asStay.end, good, places, periods)
            } else merged += asStay
        }
        // De unde si pana unde: locul opririi dinainte si al celei de dupa; apoi vehiculul.
        return merged.mapIndexed { k, seg ->
            if (seg !is Trip) seg else decideVehicle(
                seg.copy(
                    from = (merged.getOrNull(k - 1) as? Stay)?.place,
                    to = (merged.getOrNull(k + 1) as? Stay)?.place
                ),
                marks, confirmations
            )
        }
    }

    /** Peste aceasta viteza nu e camionul: limitatorul il tine la ~90 km/h. */
    const val TRUCK_MAX_KMH = 95.0

    /**
     * Vehiculul cursei, cu un scor de incredere.
     *
     * 1. Confirmarea soferului bate tot (scor 100).
     * 2. Butonul din notificarea „Pe motocicleta” (o alegere [MOTO_MARK_LEAD_MS]
     *    inainte de cursa sau in timpul ei) — tot confirmare.
     * 3. Altfel se deduce: partea de motocicleta vine din giroscop; restul se
     *    imparte intre camion si masina. In mod obisnuit e camionul (80%);
     *    capetele intr-o parcare sau un depozit il intaresc, plecarea sau sosirea
     *    acasa il slabesc (camionul nu sta acasa), iar peste [TRUCK_MAX_KMH] nu
     *    mai poate fi camion.
     */
    fun decideVehicle(t: Trip, marks: List<Mark>, confirmations: List<Confirmation>): Trip {
        val conf = confirmations.filter { it.t in t.start until t.end }.maxByOrNull { it.t }
        if (conf != null) {
            val mark = if (conf.kind == VehicleKind.TRUCK) truckMark(t, marks) else null
            return t.copy(vehicle = conf.kind, label = conf.label, odometerKm = mark?.odometerKm, score = 100, confirmed = true)
        }
        val motoMark = marks.filter { it.kind == VehicleKind.MOTO && it.t in (t.start - MOTO_MARK_LEAD_MS) until t.end }.maxByOrNull { it.t }
        if (motoMark != null) return t.copy(vehicle = VehicleKind.MOTO, label = motoMark.label, odometerKm = null, score = 100, confirmed = true)

        val share = t.motoShare ?: return t.copy(vehicle = VehicleKind.UNKNOWN, label = null, odometerKm = null, score = 0)
        val kinds = listOfNotNull(t.from?.kind, t.to?.kind)
        var truckFactor = 0.8
        if (kinds.any { it == PlaceKinds.TRUCK_PARKING || it == PlaceKinds.DEPOT }) truckFactor += 0.15
        if (kinds.any { it == PlaceKinds.HOME }) truckFactor -= 0.4
        if (t.maxSpeedKmh > TRUCK_MAX_KMH) truckFactor = 0.05
        val sMoto = share
        val sTruck = (1 - share) * truckFactor
        val sCar = (1 - share) * (1 - truckFactor)
        val (vehicle, best) = listOf(VehicleKind.MOTO to sMoto, VehicleKind.TRUCK to sTruck, VehicleKind.CAR to sCar)
            .maxByOrNull { it.second }!!
        val mark = if (vehicle == VehicleKind.TRUCK) truckMark(t, marks) else null
        return t.copy(
            vehicle = vehicle, label = mark?.label, odometerKm = mark?.odometerKm,
            score = (best * 100).toInt().coerceIn(0, 99), confirmed = false
        )
    }

    private fun truckMark(t: Trip, marks: List<Mark>): Mark? =
        marks.filter { it.kind == VehicleKind.TRUCK && it.t <= t.end && t.end - it.t <= TRUCK_MARK_MAX_AGE_MS }.maxByOrNull { it.t }

    /**
     * Cat ai stat la lucru: de la sosirea la camion pana la plecarea spre casa.
     *
     * Inceputul e sfarsitul ultimei curse care nu e cu camionul (motocicleta,
     * masina) dinaintea primei curse cu camionul; fara o asemenea cursa, chiar
     * inceputul primei curse cu camionul. Sfarsitul, simetric: inceputul primei
     * curse care nu e cu camionul dupa ultima cu camionul, altfel sfarsitul
     * ultimei curse cu camionul (sau [now], daca ziua inca nu s-a incheiat si
     * soferul e tot la lucru). Null intr-o zi fara camion.
     */
    fun workSpan(segments: List<Segment>, now: Long? = null): Pair<Long, Long>? {
        val trips = segments.filterIsInstance<Trip>()
        val firstTruck = trips.indexOfFirst { it.vehicle == VehicleKind.TRUCK }
        if (firstTruck < 0) return null
        val lastTruck = trips.indexOfLast { it.vehicle == VehicleKind.TRUCK }
        val start = trips.subList(0, firstTruck).lastOrNull { it.vehicle != VehicleKind.TRUCK }?.end
            ?: trips[firstTruck].start
        val homeTrip = trips.drop(lastTruck + 1).firstOrNull { it.vehicle != VehicleKind.TRUCK }
        val end = homeTrip?.start
            ?: if (now != null && segments.last().end >= now - 5 * MIN) now else trips[lastTruck].end
        return start to end
    }

    /**
     * Inlocuieste serii de stare [target] mai scurte de [maxLen] minute cu starea
     * vecina — cu conditia, daca e data, ca ambii vecini sa fie [onlyBetween].
     */
    private fun fillShort(state: Array<S>, first: Int, last: Int, target: S, maxLen: Int, onlyBetween: S? = null) {
        var i = first
        while (i <= last) {
            if (state[i] != target) { i++; continue }
            var j = i
            while (j <= last && state[j] == target) j++
            val before = if (i > first) state[i - 1] else null
            val after = if (j <= last) state[j] else null
            val ok = j - i < maxLen && before != null && after != null &&
                (onlyBetween == null || (before == onlyBetween && after == onlyBetween))
            if (ok) {
                val fill = if (onlyBetween != null) onlyBetween else before!!
                for (k in i until j) state[k] = fill
            }
            i = j
        }
    }

    private fun stay(t0: Long, t1: Long, pts: List<Point>, places: List<PlaceRef>, periods: List<Period>): Stay {
        val inside = pts.filter { it.t in t0 until t1 }
        val lat = inside.map { it.lat }.sorted().let { if (it.isEmpty()) 0.0 else it[it.size / 2] }
        val lon = inside.map { it.lon }.sorted().let { if (it.isEmpty()) 0.0 else it[it.size / 2] }
        val place = if (inside.isEmpty()) null else PlaceMatcher.nearest(lat, lon, places, PLACE_RADIUS_M)
        val activity = mutableMapOf<DriverStatus, Long>()
        for (p in periods) {
            val ov = minOf(p.end, t1) - maxOf(p.start, t0)
            if (ov > 0) activity[p.status] = (activity[p.status] ?: 0L) + ov
        }
        return Stay(t0, t1, place, lat, lon, activity)
    }

    private fun trip(t0: Long, t1: Long, a: Int, b: Int, kind: Array<VehicleKind>, pts: List<Point>, marks: List<Mark>): Trip {
        val known = (a until b).map { kind[it] }.filter { it != VehicleKind.UNKNOWN }
        val moto = known.count { it == VehicleKind.MOTO }
        val share = if (known.isEmpty()) null else moto.toDouble() / known.size
        val inside = pts.filter { it.t in t0 until t1 && it.accuracyM <= 25.0 }
        var dist = 0.0
        for (k in 1 until inside.size) {
            val p = inside[k - 1]; val q = inside[k]
            val d = PlaceMatcher.distanceM(p.lat, p.lon, q.lat, q.lon)
            val dt = (q.t - p.t) / 1000.0
            if (dt > 0 && d / dt < 70.0) dist += d          // sub 250 km/h; altfel e un salt GPS
        }
        return Trip(
            start = t0, end = t1, vehicle = VehicleKind.UNKNOWN,
            label = null, odometerKm = null,
            from = null, to = null, motoShare = share,
            distanceKm = dist / 1000.0,
            maxSpeedKmh = inside.maxOfOrNull { it.speedKmh } ?: 0.0
        )
    }
}
