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
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import ro.upt.tahoapp.data.AppDatabase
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
import ro.upt.tahoapp.domain.projection.ActivityProjector
import ro.upt.tahoapp.domain.rules.RuleEngine561
import ro.upt.tahoapp.export.CsvExporter
import ro.upt.tahoapp.tracking.TrackingService
import java.io.File
import java.time.Instant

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

    fun startShift(plate: String, odometerKm: Int) {
        viewModelScope.launch {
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
    enum class Dialog { History, ShiftStart, ShiftEnd }

    // ------------------------------------------------------------- export

    fun refreshExports() {
        _exportFiles.value = CsvExporter.existingFiles(context)
    }

    fun exportActivities() = export { CsvExporter.exportActivities(context, activities.value) }

    fun exportPoints() = export { CsvExporter.exportPoints(context) }

    /**
     * Exporta jurnalul de evenimente, cate un fisier pe saptamana.
     *
     * Aceasta este copia de siguranta: singurul export care poate fi reimportat.
     */
    fun exportJournal() {
        viewModelScope.launch {
            val results = CsvExporter.exportJournal(context)
            refreshExports()
            _message.value = when {
                results.isEmpty() -> "Jurnalul este gol — nimic de salvat."
                results.size == 1 -> "Salvat: ${results.first().fileName}"
                else -> "Salvate ${results.size} saptamani in Descarcari."
            }
        }
    }

    private fun export(block: suspend () -> CsvExporter.ExportResult) {
        viewModelScope.launch {
            val result = block()
            refreshExports()
            _message.value = if (result.savedToDownloads) {
                "Salvat in Descarcari: ${result.fileName}"
            } else {
                "Generat: ${result.fileName}"
            }
        }
    }

    fun open(file: File) = CsvExporter.open(context, file)

    fun share(file: File) = CsvExporter.share(context, file)

    fun consumeMessage() {
        _message.value = null
    }
}

fun DriverStatus.label(): String = when (this) {
    DriverStatus.DRIVING -> "Condus"
    DriverStatus.WORK -> "Alta munca"
    DriverStatus.AVAILABILITY -> "Disponibil"
    DriverStatus.REST -> "Repaus"
}
