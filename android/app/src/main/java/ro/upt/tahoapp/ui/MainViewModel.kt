package ro.upt.tahoapp.ui

import android.app.Application
import android.content.Context
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import ro.upt.tahoapp.data.AppDatabase
import ro.upt.tahoapp.data.Place
import ro.upt.tahoapp.data.SprintStore
import ro.upt.tahoapp.data.VehicleMark
import ro.upt.tahoapp.data.local.AppPreferences
import ro.upt.tahoapp.data.local.DeviceId
import ro.upt.tahoapp.data.local.EventFactory
import ro.upt.tahoapp.data.local.RoomEventRepository
import ro.upt.tahoapp.domain.model.Activity
import ro.upt.tahoapp.domain.model.ActivitySource
import ro.upt.tahoapp.domain.model.CarriedOverHours
import ro.upt.tahoapp.domain.model.ComplianceState
import ro.upt.tahoapp.domain.model.DriverStatus
import ro.upt.tahoapp.domain.model.EventPayload
import ro.upt.tahoapp.domain.model.EventType
import ro.upt.tahoapp.domain.gps.GpsMode
import ro.upt.tahoapp.domain.projection.ActivityProjector
import ro.upt.tahoapp.domain.projection.Gap
import ro.upt.tahoapp.domain.projection.Gaps
import ro.upt.tahoapp.domain.rules.RuleEngine561
import ro.upt.tahoapp.export.CsvExporter
import ro.upt.tahoapp.export.JournalImporter
import ro.upt.tahoapp.export.PlacesKml
import ro.upt.tahoapp.export.SprintCsv
import ro.upt.tahoapp.domain.sprint.SprintResult
import android.net.Uri
import ro.upt.tahoapp.tracking.RawRecorder
import ro.upt.tahoapp.tracking.TrackingService
import java.io.File
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ro.upt.tahoapp.domain.context.DayTimeline
import ro.upt.tahoapp.domain.context.PlaceRef

class MainViewModel(app: Application) : AndroidViewModel(app) {

    private val context: Context = app
    private val db = AppDatabase.get(app)
    private val events = RoomEventRepository(db.eventDao())
    private val factory = EventFactory(DeviceId.get(app))
    private val engine = RuleEngine561()
    private val prefs = AppPreferences(app)

    /** Ceas care declanseaza reevaluarea o data pe secunda. */
    private val ticker = flow {
        while (true) {
            emit(Instant.now())
            delay(1000)
        }
    }

    private val carriedOver = MutableStateFlow(CarriedOverHours.NONE)

    /**
     * Perioadele, reconstruite din jurnal.
     *
     * Fereastra este cea ceruta de limita bisaptamanala: parcurgerea intregului
     * istoric la fiecare secunda ar fi inutila.
     */
    val activities: StateFlow<List<Activity>> = combine(
        events.observeSince(engine.requiredWindow(Instant.now())),
        ticker
    ) { eventList, now ->
        ActivityProjector.project(eventList, now)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /**
     * Situatia de conformitate, recalculata la fiecare secunda.
     *
     * Evaluarea este o functie pura in memorie, deci costul e neglijabil
     * (cerinta CN4: sub 100 ms).
     */
    val compliance: StateFlow<ComplianceState?> = combine(
        activities,
        ticker,
        carriedOver
    ) { list, now, carried ->
        engine.evaluate(list, carried, now)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val isRunning: StateFlow<Boolean> = TrackingService.isRunning

    val pointCount: StateFlow<Int> = db.locationPointDao().observeCount()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val eventCount: StateFlow<Int> = db.eventDao().observeCount()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    private val _exportFiles = MutableStateFlow<List<File>>(emptyList())
    val exportFiles: StateFlow<List<File>> = _exportFiles

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message

    /**
     * Fals daca utilizatorul a refuzat notificarile.
     *
     * In acest caz cerintele CF13-CF16 nu pot fi indeplinite, iar aplicatia
     * trebuie sa semnaleze acest lucru in loc sa taca (CF46).
     */
    private val _notificationsEnabled = MutableStateFlow(true)
    val notificationsEnabled: StateFlow<Boolean> = _notificationsEnabled

    /** Dialogul deschis in acest moment, daca exista. */
    private val _dialog = MutableStateFlow<Dialog?>(null)
    val dialog: StateFlow<Dialog?> = _dialog

    // ------------------------------------------------------------- GPS

    private val _gpsMode = MutableStateFlow(prefs.gpsMode)
    /** Modul ales de sofer. */
    val gpsMode: StateFlow<GpsMode> = _gpsMode

    private val _intervals = MutableStateFlow(GpsMode.entries.associateWith { prefs.intervalMs(it) })
    /** Intervalul fiecarui mod; numai Custom se poate schimba. */
    val intervals: StateFlow<Map<GpsMode, Long>> = _intervals

    private val _batteryThreshold = MutableStateFlow(prefs.batteryThresholdPct)
    val batteryThreshold: StateFlow<Int> = _batteryThreshold

    /** Modul aplicat efectiv de serviciu — poate fi Night din cauza bateriei. */
    val effectiveMode: StateFlow<GpsMode?> = TrackingService.effectiveMode
    val batteryLevel: StateFlow<Int?> = TrackingService.batteryLevel
    val isCharging: StateFlow<Boolean> = TrackingService.isCharging

    /** Meniurile aplicatiei. */
    enum class Tab { TAHOGRAF, ISTORIC, LOCURI, SPRINT, SENZORI, VEHICULE, SETARI }

    private val _tab = MutableStateFlow(Tab.TAHOGRAF)
    val tab: StateFlow<Tab> = _tab

    fun selectTab(tab: Tab) { _tab.value = tab }

    // ------------------------------------------------------------ locuri

    val places: StateFlow<List<Place>> = db.placeDao().observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun savePlace(name: String, kind: String, latitude: Double, longitude: Double, accuracyM: Float) {
        viewModelScope.launch {
            db.placeDao().insert(
                Place(
                    name = name.ifBlank { "Loc fara nume" },
                    kind = kind,
                    latitude = latitude,
                    longitude = longitude,
                    accuracyM = accuracyM,
                    createdUtc = System.currentTimeMillis()
                )
            )
            _message.value = "Loc salvat: ${name.ifBlank { "Loc fara nume" }}"
        }
    }

    fun updatePlace(id: Long, name: String, kind: String) {
        viewModelScope.launch { db.placeDao().update(id, name.ifBlank { "Loc fara nume" }, kind) }
    }

    fun deletePlace(id: Long) {
        viewModelScope.launch {
            db.placeDao().delete(id)
            _message.value = "Loc sters"
        }
    }

    /** Toate locurile intr-un fisier KML, in Descarcari/TahoApp. */
    fun exportPlaces() {
        viewModelScope.launch {
            val items = db.placeDao().getAll().map { PlacesKml.Item(it.name, it.kind, it.latitude, it.longitude) }
            if (items.isEmpty()) { _message.value = "Nu exista locuri salvate"; return@launch }
            val r = CsvExporter.exportPlaces(context, items)
            refreshExports()
            _message.value = if (r.savedToDownloads) "Salvat in Descarcari/TahoApp: ${r.fileName}" else "Generat: ${r.fileName}"
        }
    }

    /** Serviciul observa schimbarea prin preferinte si reface cererea de pozitii. */
    fun setGpsMode(mode: GpsMode) {
        prefs.gpsMode = mode
        _gpsMode.value = mode
    }

    fun setInterval(mode: GpsMode, ms: Long) {
        prefs.setIntervalMs(mode, ms)
        _intervals.value = GpsMode.entries.associateWith { prefs.intervalMs(it) }
    }

    private val _sensorAccel = MutableStateFlow(prefs.sensorAccel)
    val sensorAccel: StateFlow<Boolean> = _sensorAccel

    private val _sensorGyro = MutableStateFlow(prefs.sensorGyro)
    val sensorGyro: StateFlow<Boolean> = _sensorGyro

    fun setSensorAccel(on: Boolean) { prefs.sensorAccel = on; _sensorAccel.value = on }

    fun setSensorGyro(on: Boolean) { prefs.sensorGyro = on; _sensorGyro.value = on }

    // ------------------------------------------------------------ GPX

    private val _gpxInterval = MutableStateFlow(prefs.gpxIntervalS)
    /** Secunde intre doua puncte in fisierele GPX. */
    val gpxInterval: StateFlow<Int> = _gpxInterval

    private val _gpxExporting = MutableStateFlow(false)
    val gpxExporting: StateFlow<Boolean> = _gpxExporting

    fun setGpxInterval(seconds: Int) { prefs.gpxIntervalS = seconds; _gpxInterval.value = prefs.gpxIntervalS }

    /** Cate un GPX pe zi, din toate pozitiile pastrate. */
    fun exportGpx() {
        if (_gpxExporting.value) return
        _gpxExporting.value = true
        viewModelScope.launch {
            try {
                val written = CsvExporter.exportGpx(context, _gpxInterval.value)
                refreshExports()
                _message.value = when {
                    written.isEmpty() -> "Nu exista pozitii de pus pe harta."
                    written.all { it.savedToDownloads } -> "Salvate ${written.size} fisiere GPX in Descarcari/TahoApp."
                    else -> "Generate ${written.size} fisiere GPX. Unele nu au putut fi copiate in Descarcari."
                }
            } catch (e: Exception) {
                _message.value = "GPX-ul a esuat: ${e.message}"
            } finally {
                _gpxExporting.value = false
            }
        }
    }

    // ------------------------------------------------------------ istoric

    /**
     * O zi povestita.
     *
     * @param work de la sosirea la camion pana la plecarea spre casa ([DayTimeline.workSpan])
     * @param restFrom inceputul real al opririi cu care incepe ziua (de obicei aseara), daca se stie
     * @param restUntil sfarsitul real al opririi cu care se termina ziua (de obicei maine dimineata);
     *   null daca dureaza inca sau nu se stie
     */
    data class DayView(
        val date: LocalDate,
        val segments: List<DayTimeline.Segment>,
        val work: Pair<Long, Long>?,
        val drivingMs: Long,
        val motoMs: Long,
        val motoKm: Double,
        val truckKm: Double,
        val restFrom: Long?,
        val restUntil: Long?,
        val isToday: Boolean
        // Munca si disponibilitatea nu se afiseaza: fara tahograf aplicatia nu le
        // poate deosebi (vezi docs/10 §12). Raman calculabile din jurnal:
        // val totals: Map<DriverStatus, Long>
    ) {
        val workMs: Long? get() = work?.let { it.second - it.first }
    }

    private val _selectedDay = MutableStateFlow(LocalDate.now())
    val selectedDay: StateFlow<LocalDate> = _selectedDay

    private val _day = MutableStateFlow<DayView?>(null)
    val day: StateFlow<DayView?> = _day

    private val _dayLoading = MutableStateFlow(false)
    val dayLoading: StateFlow<Boolean> = _dayLoading

    /** Zilele trecute nu se mai schimba: se calculeaza o singura data (pana la o confirmare). */
    private val dayCache = java.util.concurrent.ConcurrentHashMap<LocalDate, DayView>()

    private val _simpleView = MutableStateFlow(false)
    /** Varianta simplificata: doar cat ai stat la lucru, pe fiecare zi a saptamanii. */
    val simpleView: StateFlow<Boolean> = _simpleView

    private val _weekWork = MutableStateFlow<Map<LocalDate, DayView>>(emptyMap())
    val weekWork: StateFlow<Map<LocalDate, DayView>> = _weekWork

    private val _weekLoading = MutableStateFlow(false)
    val weekLoading: StateFlow<Boolean> = _weekLoading

    fun setSimpleView(on: Boolean) {
        _simpleView.value = on
        if (on) loadWeek() else loadDay()
    }

    fun selectDay(date: LocalDate) {
        _selectedDay.value = date
        if (_simpleView.value) loadWeek() else loadDay()
    }

    /** Reface ziua aleasa din datele salvate (pozitii, rotatie, locuri, vehicule, jurnal). */
    fun loadDay(force: Boolean = false) {
        val date = _selectedDay.value
        if (force) dayCache.remove(date)
        _dayLoading.value = true
        viewModelScope.launch {
            try {
                _day.value = dayView(date, withEdges = true)
            } catch (e: Exception) {
                _message.value = "Ziua nu s-a putut incarca: ${e.message}"
            } finally {
                _dayLoading.value = false
            }
        }
    }

    /** Toate zilele saptamanii alese, pentru varianta simplificata. */
    fun loadWeek(force: Boolean = false) {
        val monday = _selectedDay.value.with(java.time.DayOfWeek.MONDAY)
        val today = LocalDate.now()
        _weekLoading.value = true
        viewModelScope.launch {
            try {
                val out = linkedMapOf<LocalDate, DayView>()
                for (i in 0..6) {
                    val d = monday.plusDays(i.toLong())
                    if (d.isAfter(today)) break
                    if (force) dayCache.remove(d)
                    out[d] = dayView(d, withEdges = false)
                    _weekWork.value = LinkedHashMap(out)
                }
            } catch (e: Exception) {
                _message.value = "Saptamana nu s-a putut incarca: ${e.message}"
            } finally {
                _weekLoading.value = false
            }
        }
    }

    private suspend fun dayView(date: LocalDate, withEdges: Boolean): DayView {
        val today = LocalDate.now()
        dayCache[date]?.let { cached -> if (!withEdges || cached.restFrom != null || cached.restUntil != null || cached.segments.isEmpty()) return cached }
        val zone = ZoneId.systemDefault()
        val from = date.atStartOfDay(zone).toInstant().toEpochMilli()
        val to = date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val now = Instant.now()
        val nowMs = now.toEpochMilli()
        val points = db.locationPointDao().between(from, to).map {
            DayTimeline.Point(it.timeUtc, it.latitude, it.longitude, it.speedKmh, it.accuracyMeters.toDouble())
        }
        val rotation = db.sensorSecondDao().between(from, to).mapNotNull { r ->
            val x = r.gxRms; val y = r.gyRms; val z = r.gzRms
            if (r.gyroSamples <= 0 || x == null || y == null || z == null) null
            else DayTimeline.Rotation(r.timeUtc, Math.sqrt(x * x + y * y + z * z))
        }
        val places = db.placeDao().getAll().map { PlaceRef(it.name, it.kind, it.latitude, it.longitude) }
        val rawMarks = db.vehicleMarkDao().between(from - DayTimeline.TRUCK_MARK_MAX_AGE_MS, to)
        val marks = rawMarks.filter { it.kind == VehicleMark.MOTO || it.kind == VehicleMark.TRUCK }.map {
            DayTimeline.Mark(
                it.timeUtc,
                if (it.kind == VehicleMark.MOTO) DayTimeline.VehicleKind.MOTO else DayTimeline.VehicleKind.TRUCK,
                it.label, it.odometerKm
            )
        }
        val slots = vehicleSlots()
        val confirmations = rawMarks.filter { it.kind == VehicleMark.CONFIRM }.mapNotNull { m ->
            slots.firstOrNull { it.key == m.label }?.let { DayTimeline.Confirmation(m.timeUtc, it.kind, it.short) }
        }
        val activities = ActivityProjector.project(events.since(Instant.ofEpochMilli(from).minus(java.time.Duration.ofDays(3))), now)
        val periods = activities.map {
            DayTimeline.Period(it.start.toEpochMilli(), (it.end ?: now).toEpochMilli(), it.status)
        }
        val end = minOf(to, nowMs + 60_000)
        val truckSlot = slots.first { it.key == SLOT_TRUCK1 }.short.ifBlank { null }
        val carSlot = slots.first { it.key == SLOT_CAR1 }.short.ifBlank { null }
        val segments = withContext(Dispatchers.Default) {
            DayTimeline.build(from, end, points, rotation, places, marks, periods, confirmations)
        }.map { seg ->
            // Fara matricula din alegeri, se arata vehiculul din setari.
            if (seg !is DayTimeline.Trip || seg.label != null) seg
            else when (seg.vehicle) {
                DayTimeline.VehicleKind.TRUCK -> seg.copy(label = truckSlot)
                DayTimeline.VehicleKind.CAR -> seg.copy(label = carSlot)
                else -> seg
            }
        }
        var driving = 0L
        for (p in periods) if (p.status == DriverStatus.DRIVING) {
            val ov = minOf(p.end, to) - maxOf(p.start, from)
            if (ov > 0) driving += ov
        }
        val trips = segments.filterIsInstance<DayTimeline.Trip>()
        val moto = trips.filter { it.vehicle == DayTimeline.VehicleKind.MOTO }

        // Oprirea de la marginea zilei se arata cu inceputul si sfarsitul ei reale,
        // nu taiata la miezul noptii: din seara de dinainte pana la plecarea de dimineata.
        var restFrom: Long? = null
        var restUntil: Long? = null
        if (withEdges && segments.isNotEmpty()) {
            val first = segments.first()
            if (first is DayTimeline.Stay && first.start - from <= 30 * 60_000L) {
                restFrom = edgeMove(from - EDGE_LOOKUP_MS, from, places, last = true)
            }
            val lastSeg = segments.last()
            if (lastSeg is DayTimeline.Stay && date != today && to - lastSeg.end <= 30 * 60_000L) {
                restUntil = edgeMove(to, minOf(to + EDGE_LOOKUP_MS, nowMs), places, last = false)
            }
        }
        val view = DayView(
            date = date,
            segments = segments,
            work = DayTimeline.workSpan(segments, if (date == today) nowMs else null),
            drivingMs = driving,
            motoMs = moto.sumOf { it.end - it.start },
            motoKm = moto.sumOf { it.distanceKm },
            truckKm = trips.filter { it.vehicle == DayTimeline.VehicleKind.TRUCK }.sumOf { it.distanceKm },
            restFrom = restFrom,
            restUntil = restUntil,
            isToday = date == today
        )
        if (date.isBefore(today)) dayCache[date] = view
        return view
    }

    /**
     * Sfarsitul ultimei curse dinainte de [toMs] (`last = true`) sau inceputul primei
     * curse de dupa [fromMs], numai din pozitii. Null daca nu e niciuna in fereastra.
     */
    private suspend fun edgeMove(fromMs: Long, toMs: Long, places: List<PlaceRef>, last: Boolean): Long? {
        if (toMs <= fromMs) return null
        val pts = db.locationPointDao().between(fromMs, toMs).map {
            DayTimeline.Point(it.timeUtc, it.latitude, it.longitude, it.speedKmh, it.accuracyMeters.toDouble())
        }
        val segs = withContext(Dispatchers.Default) {
            DayTimeline.build(fromMs, toMs, pts, emptyList(), places, emptyList(), emptyList())
        }.filterIsInstance<DayTimeline.Trip>()
        return if (last) segs.lastOrNull()?.end else segs.firstOrNull()?.start
    }

    /** Pune vehiculul ales pe cursa (dupa mijlocul ei), apoi reface ziua. */
    fun confirmTrip(trip: DayTimeline.Trip, slotKey: String) {
        viewModelScope.launch {
            db.vehicleMarkDao().insert(
                VehicleMark(timeUtc = (trip.start + trip.end) / 2, kind = VehicleMark.CONFIRM, label = slotKey)
            )
            val date = Instant.ofEpochMilli(trip.start).atZone(ZoneId.systemDefault()).toLocalDate()
            dayCache.remove(date)
            if (date == _selectedDay.value) loadDay()
            _message.value = "Vehicul confirmat: ${vehicleSlots().firstOrNull { it.key == slotKey }?.display ?: slotKey}"
        }
    }

    /** O oprire din istoric devine loc salvat. */
    fun saveStayAsPlace(name: String, kind: String, stay: DayTimeline.Stay) {
        savePlace(name, kind, stay.lat, stay.lon, DayTimeline.MAX_ACCURACY_M.toFloat() / 2)
        dayCache.clear()
        viewModelScope.launch { delay(300); loadDay() }
    }

    // ------------------------------------------------------------ vehicule si 0–100 permanent

    /**
     * Un vehicul din setari: Motocicleta 1 si 2, Camion 1, Masina 1.
     * [display] apare in istoric si in notificari: numele, altfel titlul, plus matricula.
     */
    data class VehicleSlot(val key: String, val title: String, val kind: DayTimeline.VehicleKind, val name: String, val plate: String) {
        val display: String get() = listOf(name.ifBlank { title }, plate).filter { it.isNotBlank() }.joinToString(" ")
        /** In istoric, langa simbolul vehiculului: matricula, altfel numele; gol daca nu e niciuna. */
        val short: String get() = plate.ifBlank { name }
    }

    private fun vehicleSlots(): List<VehicleSlot> = listOf(
        VehicleSlot(SLOT_MOTO1, "Motocicleta 1", DayTimeline.VehicleKind.MOTO, prefs.moto1Name, prefs.moto1Plate),
        VehicleSlot(SLOT_MOTO2, "Motocicleta 2", DayTimeline.VehicleKind.MOTO, prefs.moto2Name, prefs.moto2Plate),
        VehicleSlot(SLOT_TRUCK1, "Camion 1", DayTimeline.VehicleKind.TRUCK, prefs.truck1Name, prefs.truck1Plate),
        VehicleSlot(SLOT_CAR1, "Masina 1", DayTimeline.VehicleKind.CAR, prefs.car1Name, prefs.car1Plate)
    )

    private val _vehicles = MutableStateFlow(vehicleSlots())
    val vehicles: StateFlow<List<VehicleSlot>> = _vehicles

    fun setVehicle(key: String, name: String, plate: String) {
        when (key) {
            SLOT_MOTO1 -> { prefs.moto1Name = name; prefs.moto1Plate = plate }
            SLOT_MOTO2 -> { prefs.moto2Name = name; prefs.moto2Plate = plate }
            SLOT_TRUCK1 -> { prefs.truck1Name = name; prefs.truck1Plate = plate }
            SLOT_CAR1 -> { prefs.car1Name = name; prefs.car1Plate = plate }
        }
        _vehicles.value = vehicleSlots()
        dayCache.clear()
    }

    private val _afterDriving = MutableStateFlow(prefs.afterDrivingStatus)
    /** Ce se pune cand nu se mai detecteaza mers. */
    val afterDriving: StateFlow<DriverStatus> = _afterDriving

    fun setAfterDriving(status: DriverStatus) {
        prefs.afterDrivingStatus = status
        _afterDriving.value = prefs.afterDrivingStatus
    }

    private val _sprintAuto = MutableStateFlow(prefs.sprintAuto)
    val sprintAuto: StateFlow<Boolean> = _sprintAuto

    fun setSprintAuto(on: Boolean) {
        prefs.sprintAuto = on
        _sprintAuto.value = on
        _message.value = if (on) "0–100 pornit: se salveaza fiecare accelerare si franare" else "0–100 oprit"
    }

    /** Istoricul se reincarca dupa fiecare cursa salvata de serviciu. */
    fun reloadSprints() {
        viewModelScope.launch { _sprints.value = sprintStore.load() }
    }

    // ------------------------------------------------------------ sprint

    private val sprintStore = SprintStore(app)
    private val _sprints = MutableStateFlow(runCatching { sprintStore.load() }.getOrDefault(emptyList()))
    /** Cursele de acceleratie si franare, cele mai noi primele. */
    val sprints: StateFlow<List<SprintCsv.Record>> = _sprints

    fun saveSprint(vehicle: String, result: SprintResult) {
        viewModelScope.launch {
            runCatching { sprintStore.add(SprintCsv.Record(vehicle, result)) }
                .onFailure { _message.value = "Cursa nu s-a putut salva: ${it.message}" }
            _sprints.value = sprintStore.load()
        }
    }

    fun deleteSprint(startMillis: Long) {
        viewModelScope.launch {
            sprintStore.remove(startMillis)
            _sprints.value = sprintStore.load()
        }
    }

    fun exportSprints() {
        viewModelScope.launch {
            if (_sprints.value.isEmpty()) { _message.value = "Nu exista curse salvate"; return@launch }
            val r = runCatching { sprintStore.export() }.getOrElse {
                _message.value = "Exportul a esuat: ${it.message}"; return@launch
            }
            refreshExports()
            _message.value = if (r.savedToDownloads) "Salvat in Descarcari/TahoApp: ${r.fileName}" else "Generat: ${r.fileName}"
        }
    }

    // ------------------------------------------------------------ inregistrare bruta

    /** Starea inregistrarii brute de senzori (frecventa maxima, cateva minute). */
    val rawState: StateFlow<RawRecorder.State> = RawRecorder.state

    fun startRawRecording(label: String, durationS: Int) = RawRecorder.start(context, label, durationS)

    fun stopRawRecording() = RawRecorder.stop()

    fun setBatteryThreshold(pct: Int) {
        prefs.batteryThresholdPct = pct
        _batteryThreshold.value = prefs.batteryThresholdPct
    }

    // ------------------------------------------------- intervale fara date

    /**
     * Intervalele inchise care nu au fost completate: ture oprite si repornite
     * fara introducere manuala, sau intreruperi ale serviciului.
     */
    val pendingGaps: StateFlow<List<Gap>> = events
        .observeSince(Instant.now().minus(GAP_LOOKBACK))
        .map { Gaps.pending(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _entryGap = MutableStateFlow<Gap?>(null)
    /** Intervalul pentru care se cere acum introducerea manuala. */
    val entryGap: StateFlow<Gap?> = _entryGap

    /** Tura care asteapta introducerea manuala ca sa porneasca. */
    private var pendingStart: Pair<String, Int>? = null

    val lastPlate: String get() = prefs.lastPlate
    val lastOdometer: Int get() = prefs.lastOdometer

    init {
        refreshExports()
        refreshPermissions()
        restoreDeclaredHistory()

        if (!prefs.onboardingDone) {
            _dialog.value = Dialog.History
        }
    }

    /**
     * Reia orele declarate din jurnal.
     *
     * Fara acest pas, dupa fiecare repornire a aplicatiei contoarele
     * saptamanale ar reveni la zero, desi soferul le declarase deja.
     */
    private fun restoreDeclaredHistory() {
        viewModelScope.launch {
            // Daca jurnalul incepe inaintea saptamanii trecute, contoarele saptamanal
            // si bisaptamanal se calculeaza integral din el: orele de dinaintea
            // instalarii nu mai conteaza, iar avertismentul „orientative” nu mai are rost.
            val earliest = db.eventDao().earliestOccurredAt()
            val previousWeekStart = ro.upt.tahoapp.domain.rules.CalendarWeek.containing(Instant.now()).previous().start
            if (earliest != null && earliest <= previousWeekStart.toEpochMilli()) {
                carriedOver.value = CarriedOverHours(declared = true)
                return@launch
            }
            events.since(engine.requiredWindow(Instant.now()))
                .lastOrNull { it.type == EventType.HISTORY_DECLARED }
                ?.let { event ->
                    (event.payload as? EventPayload.HistoryDeclared)?.let { p ->
                        carriedOver.value = CarriedOverHours(
                            currentWeek = java.time.Duration.ofMinutes(p.currentWeekMinutes),
                            previousWeek = java.time.Duration.ofMinutes(p.previousWeekMinutes),
                            declared = true
                        )
                    }
                }
        }
    }

    fun refreshPermissions() {
        _notificationsEnabled.value =
            NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    // ------------------------------------------------------------ comenzi

    /** Butonul de pornire deschide intai dialogul de tura (CF38-CF40). */
    fun requestStart() {
        _dialog.value = Dialog.ShiftStart
    }

    fun requestStop() {
        _dialog.value = Dialog.ShiftEnd
    }

    fun dismissDialog() {
        _dialog.value = null
    }

    /**
     * Ca la introducerea cartelei in tahograf: daca de la ultima oprire a trecut
     * mai mult de un minut, se cere intai ce a facut soferul intre timp.
     */
    fun startShift(plate: String, odometerKm: Int) {
        viewModelScope.launch {
            val now = Instant.now()
            val gap = Gaps.openGap(events.since(now.minus(GAP_LOOKBACK)), now)
            if (gap == null) {
                doStartShift(plate, odometerKm)
            } else {
                pendingStart = plate to odometerKm
                _entryGap.value = gap
                _dialog.value = Dialog.ManualEntry
            }
        }
    }

    /** Deschide introducerea manuala pentru un interval ramas necompletat. */
    fun openGapEntry(gap: Gap) {
        pendingStart = null
        _entryGap.value = gap
        _dialog.value = Dialog.ManualEntry
    }

    /** Adevarat daca introducerea manuala in curs precede pornirea unei ture. */
    val entryBeforeStart: Boolean get() = pendingStart != null

    /**
     * Scrie activitatile declarate pentru interval, apoi — daca e cazul — porneste tura.
     *
     * @param choices activitatea si sfarsitul fiecarui segment; ultimul are
     *   sfarsitul null si se incheie odata cu intervalul
     */
    fun fillGap(choices: List<Pair<DriverStatus, Instant?>>) {
        val shown = _entryGap.value ?: return
        val start = pendingStart
        // La pornire, intervalul se incheie acum, nu cand s-a deschis dialogul.
        val gap = if (start != null) shown.copy(end = Instant.now()) else shown
        val segments = Gaps.segments(gap, choices)
        if (segments == null) {
            _message.value = "Orele nu se potrivesc cu intervalul. Verifica ordinea lor."
            return
        }

        viewModelScope.launch {
            segments.forEach { seg ->
                events.append(
                    factory.statusChanged(
                        status = seg.status,
                        occurredAt = seg.start,
                        source = ActivitySource.MANUAL,
                        manual = true
                    )
                )
            }
            _entryGap.value = null
            _dialog.value = null
            if (start != null) {
                pendingStart = null
                doStartShift(start.first, start.second)
            } else {
                _message.value = "Interval completat"
            }
        }
    }

    fun cancelGapEntry() {
        if (pendingStart != null) _message.value = "Tura nu a fost pornita"
        pendingStart = null
        _entryGap.value = null
        _dialog.value = null
    }

    // ------------------------------------------------------------ vehicule

    /**
     * Notificarea „ai ajuns la camion” a fost atinsa: cu tura pornita se cer doar
     * matricula si kilometrii; fara tura, se porneste tura (ca la introducerea cartelei).
     */
    fun openTruckPrompt() {
        _tab.value = Tab.TAHOGRAF
        _dialog.value = if (TrackingService.isRunning.value) Dialog.TruckArrival else Dialog.ShiftStart
    }

    /** Camionul luat acum: matricula si kilometrajul, pentru meniul Ziua. */
    fun recordTruck(plate: String, odometerKm: Int) {
        viewModelScope.launch {
            db.vehicleMarkDao().insert(
                VehicleMark(
                    timeUtc = System.currentTimeMillis(), kind = VehicleMark.TRUCK,
                    label = plate, odometerKm = odometerKm.takeIf { it > 0 }
                )
            )
            prefs.lastPlate = plate
            if (odometerKm > 0) prefs.lastOdometer = odometerKm
            _dialog.value = null
            _message.value = "Camion $plate" + if (odometerKm > 0) " · $odometerKm km" else ""
        }
    }

    private fun doStartShift(plate: String, odometerKm: Int) {
        viewModelScope.launch {
            db.vehicleMarkDao().insert(
                VehicleMark(
                    timeUtc = System.currentTimeMillis(), kind = VehicleMark.TRUCK,
                    label = plate, odometerKm = odometerKm.takeIf { it > 0 }
                )
            )
            events.append(
                factory.shiftStarted(
                    driverId = prefs.driverName.ifBlank { "sofer" },
                    vehicleId = null,
                    plateNumber = plate,
                    odometerKm = odometerKm
                )
            )
            prefs.lastPlate = plate
            if (odometerKm > 0) prefs.lastOdometer = odometerKm

            _dialog.value = null
            TrackingService.start(context)
            _message.value = "Tura pornita — $plate"
        }
    }

    fun endShift(odometerKm: Int) {
        viewModelScope.launch {
            events.append(factory.shiftEnded(odometerKm))
            if (odometerKm > 0) prefs.lastOdometer = odometerKm

            _dialog.value = null
            TrackingService.stop(context)
            _message.value = "Tura incheiata"
        }
    }

    /**
     * Schimbarea manuala a starii (CF4).
     *
     * Nu modifica nimic: adauga un eveniment nou, marcat ca introdus manual,
     * care va fi deosebit de cele detectate automat (CF20).
     */
    fun setStatus(status: DriverStatus) {
        viewModelScope.launch {
            events.append(
                factory.statusChanged(
                    status = status,
                    occurredAt = Instant.now(),
                    source = ActivitySource.MANUAL,
                    manual = true
                )
            )
            TrackingService.notifyManualStatus(status)
            _message.value = "Stare consemnata: ${status.label()}"
        }
    }

    fun declareHistory(currentWeekHours: Double, previousWeekHours: Double) {
        viewModelScope.launch {
            val current = (currentWeekHours * 60).toLong()
            val previous = (previousWeekHours * 60).toLong()

            events.append(factory.historyDeclared(current, previous))
            carriedOver.value = CarriedOverHours(
                currentWeek = java.time.Duration.ofMinutes(current),
                previousWeek = java.time.Duration.ofMinutes(previous),
                declared = true
            )
            prefs.onboardingDone = true
            _dialog.value = null
            _message.value = "Ore declarate: %.1f + %.1f".format(currentWeekHours, previousWeekHours)
        }
    }

    fun skipHistory() {
        prefs.onboardingDone = true
        _dialog.value = null
    }

    /** Dialogul care poate fi deschis peste ecranul principal. */
    enum class Dialog { History, ShiftStart, ShiftEnd, ManualEntry, TruckArrival }


    // ------------------------------------------------------------- export

    fun refreshExports() {
        _exportFiles.value = CsvExporter.existingFiles(context)
    }

    /** Exportul ruleaza; butonul se dezactiveaza ca sa nu porneasca doua deodata. */
    private val _exporting = MutableStateFlow(false)
    val exporting: StateFlow<Boolean> = _exporting

    /**
     * Exporta tot: jurnalul si activitatile pe saptamani, pozitiile pe zile.
     *
     * Jurnalul este copia de siguranta — singurul fisier care poate fi reimportat.
     */
    fun exportAll() {
        if (_exporting.value) return
        _exporting.value = true
        viewModelScope.launch {
            try {
                val summary = CsvExporter.exportAll(context)
                refreshExports()
                val n = summary.written.size
                val skipped = if (summary.skippedDays > 0) ", ${summary.skippedDays} zile neschimbate" else ""
                _message.value = when {
                    n == 0 && summary.skippedDays == 0 -> "Nu exista inca date de salvat."
                    summary.allInDownloads -> "Salvate $n fisiere in Descarcari/TahoApp$skipped."
                    else -> "Generate $n fisiere$skipped. Unele nu au putut fi copiate in Descarcari."
                }
            } catch (e: Exception) {
                _message.value = "Exportul a esuat: ${e.message}"
            } finally {
                _exporting.value = false
            }
        }
    }

    /** Restaureaza jurnalul din fisierele alese (F1.4). Fara dubluri, oricate repetari. */
    fun importJournal(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            val r = try {
                JournalImporter.import(context, uris)
            } catch (e: Exception) {
                _message.value = "Importul a esuat: ${e.message}"
                return@launch
            }
            val parts = mutableListOf("${r.added} evenimente noi")
            if (r.alreadyPresent > 0) parts += "${r.alreadyPresent} existau deja"
            if (r.invalidRows > 0) parts += "${r.invalidRows} randuri ilizibile"
            if (r.rejectedFiles.isNotEmpty()) parts += "${r.rejectedFiles.size} fisiere nu sunt jurnal"
            _message.value = "Import: " + parts.joinToString(", ")
        }
    }

    fun open(file: File) = CsvExporter.open(context, file)

    fun share(file: File) = CsvExporter.share(context, file)

    fun consumeMessage() {
        _message.value = null
    }

    companion object {
        /** Cat de departe in urma se cauta intervale necompletate. */
        private val GAP_LOOKBACK: Duration = Duration.ofDays(60)

        const val SLOT_MOTO1 = "MOTO1"
        const val SLOT_MOTO2 = "MOTO2"
        const val SLOT_TRUCK1 = "TRUCK1"
        const val SLOT_CAR1 = "CAR1"
        /** Cat de departe se cauta, inainte si dupa zi, capetele opririi de noapte. */
        private const val EDGE_LOOKUP_MS = 18 * 3_600_000L
    }
}

fun DriverStatus.label(): String = when (this) {
    DriverStatus.DRIVING -> "Condus"
    DriverStatus.WORK -> "Alta munca"
    DriverStatus.AVAILABILITY -> "Disponibil"
    DriverStatus.REST -> "Repaus"
}
