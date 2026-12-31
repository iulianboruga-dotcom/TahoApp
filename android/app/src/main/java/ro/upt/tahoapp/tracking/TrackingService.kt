package ro.upt.tahoapp.tracking

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.os.BatteryManager
import android.location.Location
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import ro.upt.tahoapp.MainActivity
import ro.upt.tahoapp.TahoApplication
import ro.upt.tahoapp.data.AppDatabase
import ro.upt.tahoapp.data.LocationPoint
import ro.upt.tahoapp.data.SensorSecondRow
import ro.upt.tahoapp.data.local.AppPreferences
import ro.upt.tahoapp.data.local.DeviceId
import ro.upt.tahoapp.data.local.EventFactory
import ro.upt.tahoapp.data.local.RoomEventRepository
import ro.upt.tahoapp.R
import ro.upt.tahoapp.data.SprintStore
import ro.upt.tahoapp.data.VehicleMark
import ro.upt.tahoapp.domain.context.GpsStallDetector
import ro.upt.tahoapp.domain.context.PlaceKinds
import ro.upt.tahoapp.domain.context.PlaceMatcher
import ro.upt.tahoapp.domain.context.PlaceRef
import ro.upt.tahoapp.domain.context.SprintAuto
import ro.upt.tahoapp.domain.detection.MinuteTracker
import ro.upt.tahoapp.export.SprintCsv
import ro.upt.tahoapp.domain.sensors.SensorSecond
import ro.upt.tahoapp.domain.gps.BatteryPolicy
import ro.upt.tahoapp.domain.gps.GpsMode
import ro.upt.tahoapp.domain.model.ActivitySource
import ro.upt.tahoapp.domain.model.CarriedOverHours
import ro.upt.tahoapp.domain.model.DriverStatus
import ro.upt.tahoapp.domain.model.EventPayload
import ro.upt.tahoapp.domain.model.EventType
import ro.upt.tahoapp.domain.notifications.WarningEvaluator
import ro.upt.tahoapp.domain.projection.ActivityProjector
import ro.upt.tahoapp.domain.projection.Gaps
import ro.upt.tahoapp.domain.rules.RuleEngine561
import java.time.Duration
import java.time.Instant

/**
 * Serviciu de tip foreground care primeste pozitiile de la Location API si
 * consemneaza schimbarile de stare in jurnalul de evenimente.
 *
 * Serviciul nu deschide si nu inchide perioade: adauga un singur eveniment la
 * fiecare tranzitie confirmata. Perioadele rezulta din parcurgerea jurnalului,
 * deci nu exista nicio operatie de modificare (decizia DA-7).
 *
 * ## Intervalul pozitiilor
 *
 * Fix, dat de modul GPS ales de sofer — vezi [GpsMode]. Nu mai depinde de stare:
 * varianta adaptiva, rara in repaus, pierdea inceputul perioadelor de condus.
 * Singura schimbare automata este trecerea pe Night la baterie descarcata
 * ([BatteryPolicy]).
 *
 * ## Pornirea
 *
 * O tura noua porneste intotdeauna din repaus. O repornire dupa o intrerupere
 * lunga inchide tura la ultimul semn de viata si deschide una noua — vezi [Gaps].
 */
class TrackingService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var client: FusedLocationProviderClient
    private lateinit var db: AppDatabase
    private lateinit var events: RoomEventRepository
    private lateinit var factory: EventFactory
    private lateinit var prefs: AppPreferences
    private lateinit var notifications: NotificationScheduler

    /** Detectarea minut cu minut — vezi [MinuteTracker]. */
    private val tracker = MinuteTracker()
    private val engine = RuleEngine561()
    private var carriedOver = CarriedOverHours.NONE
    private var lastLocation: Location? = null

    // ---------------------------------------------------------- context (docs/10 §12)
    private lateinit var contextNotifier: ContextNotifier
    private lateinit var sprintStore: SprintStore

    /** Locurile salvate, tinute la zi din baza de date. */
    @Volatile private var places: List<PlaceRef> = emptyList()
    private var wasHome = false
    private var homeEnteredAt = 0L
    private var homeRestApplied = false
    private var wasParking = false
    private var parkingEnteredAt = 0L
    private var parkingPrompted = false
    private val sprintAuto = SprintAuto()
    /** GPS-ul blocat (docs/12 §4.2): anunta soferul sa reporneasca telefonul. */
    private val gpsStall = GpsStallDetector()

    /** Intervalul aplicat in acest moment; 0 inainte de prima cerere. */
    private var appliedIntervalMs = 0L

    /** Serviciul a fost deja initializat; un al doilea `onStartCommand` nu mai repeta nimic. */
    private var started = false

    private var batteryPct: Int? = null
    private var charging = false
    private var settingsListener: SharedPreferences.OnSharedPreferenceChangeListener? = null
    private var sensors: SensorCollector? = null

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            readBattery(intent)
            applyGpsSettings()
        }
    }

    /**
     * Pozitiile se proceseaza strict in ordinea sosirii, de un singur consumator.
     * La 1 Hz, cate o corutina separata pentru fiecare pozitie le-ar putea
     * procesa in alta ordine decat au sosit.
     */
    private val samples = Channel<Location>(Channel.UNLIMITED)

    /** Automatul de detectare nu este sigur la acces concurent: pozitii, tact, alegeri manuale. */
    private val trackerLock = Mutex()

    private val callback = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            result.lastLocation?.let { samples.trySend(it) }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        db = AppDatabase.get(this)
        events = RoomEventRepository(db.eventDao())
        factory = EventFactory(DeviceId.get(this))
        prefs = AppPreferences(this)
        notifications = NotificationScheduler(this)
        contextNotifier = ContextNotifier(this)
        sprintStore = SprintStore(this)
        client = LocationServices.getFusedLocationProviderClient(this)

        // Inregistrarea intoarce imediat ultima stare cunoscuta a bateriei.
        ContextCompat.registerReceiver(
            this, batteryReceiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )?.let { readBattery(it) }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val since = _statusSince.value ?: Instant.now()
        startForeground(NOTIFICATION_ID, buildNotification(_currentStatus.value, Duration.between(since, Instant.now())))
        _isRunning.value = true
        prefs.trackingDesired = true
        TrackingWatchdog.schedule(this)

        // Supravegherea (TrackingWatchdog) poate cere pornirea unui serviciu deja
        // pornit. Fara aceasta verificare, fiecare cerere ar adauga inca un tact
        // si inca un colector.
        if (started) return START_STICKY
        started = true

        tracker.stopStatus = prefs.afterDrivingStatus
        settingsListener = prefs.onGpsSettingsChanged {
            applyGpsSettings()
            applySensors()
            tracker.stopStatus = prefs.afterDrivingStatus
        }
        sensors = SensorCollector(this) { second ->
            rotationOf(second)?.let { g ->
                scope.launch { trackerLock.withLock { tracker.onRotation(second.timeUtc, g) } }
            }
            scope.launch {
                db.sensorSecondDao().insert(
                    SensorSecondRow(
                        timeUtc = second.timeUtc, accSamples = second.accSamples,
                        axRms = second.axRms, ayRms = second.ayRms, azRms = second.azRms,
                        axVar = second.axVar, ayVar = second.ayVar, azVar = second.azVar,
                        accMagMean = second.accMagMean, accMagMin = second.accMagMin, accMagMax = second.accMagMax,
                        gyroSamples = second.gyroSamples,
                        gxRms = second.gxRms, gyRms = second.gyRms, gzRms = second.gzRms
                    )
                )
            }
        }
        applySensors()

        scope.launch {
            restoreFromJournal()
            prefs.serviceHeartbeat = System.currentTimeMillis()
            applyGpsSettings()
            updateNotification()
            runTicker()
        }

        scope.launch {
            for (location in samples) handleLocation(location)
        }

        scope.launch {
            db.placeDao().observeAll().collect { list ->
                places = list.map { PlaceRef(it.name, it.kind, it.latitude, it.longitude) }
            }
        }

        scope.launch {
            manualOverrides.collect { status ->
                trackerLock.withLock { tracker.overrideState(status) }
                _currentStatus.value = status
                _statusSince.value = Instant.now()
                updateNotification()
            }
        }

        return START_STICKY
    }

    override fun onDestroy() {
        client.removeLocationUpdates(callback)
        sensors?.stop()
        runCatching { unregisterReceiver(batteryReceiver) }
        settingsListener?.let { prefs.removeListener(it) }
        _isRunning.value = false
        _effectiveMode.value = null
        samples.close()
        scope.cancel()
        super.onDestroy()
    }

    // ------------------------------------------------------------- initializare

    /**
     * Stabileste starea de pornire si **aliniaza automatul de detectare la ea**.
     *
     * Trei cazuri:
     *
     * 1. **Tura noua** — soferul a apasat Porneste. Se porneste din repaus, cu un
     *    eveniment nou. Starea turei precedente nu se reia: daca ieri s-a apasat
     *    Opreste in timpul condusului, azi s-ar fi pornit direct in „Condus”,
     *    cu ora de ieri.
     * 2. **Repornire dupa o intrerupere** — serviciul a tacut mai mult de
     *    [Gaps.INTERRUPTION_MIN]. Tura se inchide automat la ultimul semn de
     *    viata, se deschide una noua acum, din repaus. Golul ramane de completat
     *    de sofer. Aceasta este rezolvarea defectului D1.
     * 3. **Repornire scurta** — se continua starea din jurnal, ca inainte.
     *
     * Alinierea automatului e esentiala: fara ea, automatul porneste din repaus
     * in timp ce jurnalul spune altceva, tranzitiile nu se mai emit, iar perioada
     * ramane deschisa la nesfarsit.
     */
    private suspend fun restoreFromJournal() {
        val now = Instant.now()
        val recent = events.since(engine.requiredWindow(now))

        val heartbeat = prefs.serviceHeartbeat
        val silentFor = if (heartbeat > 0) Duration.ofMillis(now.toEpochMilli() - heartbeat) else Duration.ZERO
        val lastShift = recent.lastOrNull {
            it.type == EventType.SHIFT_STARTED || it.type == EventType.SHIFT_ENDED
        }
        val shiftOpen = lastShift == null || lastShift.type == EventType.SHIFT_STARTED

        when {
            Gaps.isFreshShift(recent) -> startInRest(now)

            shiftOpen && silentFor >= Gaps.INTERRUPTION_MIN -> {
                val lastAlive = Instant.ofEpochMilli(heartbeat)
                events.append(factory.shiftEnded(null, lastAlive, automatic = true))
                events.append(
                    factory.shiftStarted(
                        driverId = prefs.driverName.ifBlank { "sofer" },
                        vehicleId = null,
                        plateNumber = prefs.lastPlate.ifBlank { null },
                        odometerKm = null,
                        occurredAt = now
                    )
                )
                startInRest(now)
            }

            else -> {
                val lastStatus = recent.lastOrNull { it.type == EventType.STATUS_CHANGED }
                val status = (lastStatus?.payload as? EventPayload.StatusChanged)?.status
                if (status == null) startInRest(now) else applyState(status, lastStatus.occurredAt)
            }
        }

        // Orele declarate de sofer inaintea instalarii (CF28-CF32).
        recent.lastOrNull { it.type == EventType.HISTORY_DECLARED }
            ?.let { declared ->
                (declared.payload as? EventPayload.HistoryDeclared)?.let { p ->
                    carriedOver = CarriedOverHours(
                        currentWeek = Duration.ofMinutes(p.currentWeekMinutes),
                        previousWeek = Duration.ofMinutes(p.previousWeekMinutes),
                        declared = true
                    )
                }
            }
    }

    private suspend fun startInRest(now: Instant) {
        events.append(factory.statusChanged(DriverStatus.REST, now, ActivitySource.GPS))
        applyState(DriverStatus.REST, now)
    }

    private suspend fun applyState(status: DriverStatus, since: Instant) {
        trackerLock.withLock { tracker.overrideState(status) }
        _currentStatus.value = status
        _statusSince.value = since
    }

    // ------------------------------------------------------------------- pozitii

    private fun startLocationUpdates(intervalMs: Long) {
        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, intervalMs)
            .setMinUpdateIntervalMillis(intervalMs)
            .setWaitForAccurateLocation(false)
            .build()

        try {
            client.removeLocationUpdates(callback)
            client.requestLocationUpdates(request, callback, mainLooper)
            appliedIntervalMs = intervalMs
        } catch (e: SecurityException) {
            stopSelf()
        }
    }

    /**
     * Aplica modul ales, corectat de regula bateriei, si intervalul lui.
     *
     * Se apeleaza la pornire, la orice schimbare a setarilor si la orice
     * schimbare a bateriei. Cererea catre Location API se reface numai daca
     * intervalul s-a schimbat.
     */
    @Synchronized
    private fun applyGpsSettings() {
        val decision = BatteryPolicy.decide(
            chosen = prefs.gpsMode,
            batteryPct = batteryPct,
            charging = charging,
            latched = prefs.batteryLowLatched,
            thresholdPct = prefs.batteryThresholdPct,
            intervalOf = { prefs.intervalMs(it) }
        )
        if (decision.lowBatteryLatched != prefs.batteryLowLatched) {
            prefs.batteryLowLatched = decision.lowBatteryLatched
        }
        // Cu 0–100 pornit, mereu Maxim: la 2–5 s intre pozitii timpii n-ar mai insemna nimic.
        val effective = if (prefs.sprintAuto) GpsMode.MAXIM else decision.effective
        _effectiveMode.value = effective
        _batteryPct.value = batteryPct
        _charging.value = charging

        if (!started) return
        val interval = prefs.intervalMs(effective)
        if (interval != appliedIntervalMs) startLocationUpdates(interval)
    }

    /** Marimea rotatiei unei secunde (rad/s), sau null daca giroscopul n-a dat citiri. */
    private fun rotationOf(second: SensorSecond): Double? {
        if (second.gyroSamples <= 0) return null
        val x = second.gxRms ?: return null
        val y = second.gyRms ?: return null
        val z = second.gzRms ?: return null
        return Math.sqrt(x * x + y * y + z * z)
    }

    /** Porneste sau opreste senzorii, dupa setari. */
    private fun applySensors() {
        sensors?.apply(prefs.sensorAccel, prefs.sensorGyro)
    }

    private fun readBattery(intent: Intent) {
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        if (level >= 0 && scale > 0) batteryPct = level * 100 / scale
        charging = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
    }

    private suspend fun handleLocation(location: Location) {
        val accuracy = if (location.hasAccuracy()) location.accuracy else Float.MAX_VALUE
        trackerLock.withLock {
            gpsStall.onFix(System.currentTimeMillis(), location.latitude, location.longitude, accuracy.toDouble())
        }
        if (accuracy > MAX_STORED_ACCURACY_METERS) return

        val time = System.currentTimeMillis()
        val speedKmh = resolveSpeedKmh(location)
        val stepMeters = lastLocation?.distanceTo(location)?.toDouble() ?: 0.0
        lastLocation = location

        run {
            db.locationPointDao().insert(
                LocationPoint(
                    timeUtc = time,
                    latitude = location.latitude,
                    longitude = location.longitude,
                    speedKmh = speedKmh,
                    stepMeters = stepMeters,
                    accuracyMeters = accuracy,
                    altitude = if (location.hasAltitude()) location.altitude else 0.0,
                    bearing = if (location.hasBearing()) location.bearing else -1f,
                    gpsMode = _effectiveMode.value?.name ?: "",
                    batteryPct = batteryPct ?: -1
                )
            )

            // Toate pozitiile ajung la detectare; cele imprecise le filtreaza ea.
            // Deciziile se iau minut cu minut, la tact, nu la fiecare pozitie.
            val home = accuracy <= CONTEXT_ACCURACY_METERS &&
                PlaceMatcher.isAt(PlaceKinds.HOME, location.latitude, location.longitude, places)
            trackerLock.withLock {
                tracker.onSample(time, location.latitude, location.longitude, speedKmh, accuracy.toDouble())
                if (home) tracker.onAtHome(time)
            }
            onContext(time, location, home, speedKmh, accuracy.toDouble())
        }
    }

    /**
     * Regulile bazate pe loc si pe vehicul:
     *
     * - **acasa e pauza** — la sosirea acasa (dupa un minut in raza), starea trece
     *   pe repaus o singura data; o alegere manuala ulterioara e respectata;
     * - **la camion** — la intrarea in parcarea camionului, venind cu motocicleta,
     *   se intreaba matricula si kilometrii (cel mult o data la 6 ore);
     * - **0–100 permanent** — daca e pornit, fiecare accelerare si franare se salveaza
     *   (nu acasa, unde saltul GPS ar da curse false).
     */
    private suspend fun onContext(time: Long, location: Location, home: Boolean, speedKmh: Double, accuracy: Double) {
        // ---- acasa
        if (home && !wasHome) { homeEnteredAt = time; homeRestApplied = false }
        wasHome = home
        if (home && !homeRestApplied && time - homeEnteredAt >= CONTEXT_DWELL_MS) {
            homeRestApplied = true
            if (_currentStatus.value != DriverStatus.REST) {
                val since = _statusSince.value?.toEpochMilli() ?: 0L
                val at = Instant.ofEpochMilli(maxOf(homeEnteredAt, since + 1))
                events.append(factory.statusChanged(DriverStatus.REST, at, ActivitySource.GPS))
                applyState(DriverStatus.REST, at)
                updateNotification()
            }
        }

        // ---- parcarea camionului
        val parking = accuracy <= CONTEXT_ACCURACY_METERS &&
            PlaceMatcher.isAt(PlaceKinds.TRUCK_PARKING, location.latitude, location.longitude, places)
        if (parking && !wasParking) { parkingEnteredAt = time; parkingPrompted = false }
        wasParking = parking
        if (parking && !parkingPrompted && time - parkingEnteredAt >= CONTEXT_DWELL_MS) {
            parkingPrompted = true
            val lastMoto = trackerLock.withLock { tracker.lastMotoMinute }
            val cameByMoto = lastMoto != null && time - lastMoto <= ARRIVAL_BY_MOTO_MS
            if (cameByMoto && time - prefs.lastTruckPromptUtc >= TRUCK_PROMPT_GAP_MS) {
                prefs.lastTruckPromptUtc = time
                contextNotifier.askTruck()
            }
        }

        // ---- 0–100 permanent
        if (!prefs.sprintAuto) return
        if (home) { sprintAuto.reset(); return }
        val results = sprintAuto.onSpeed(time, speedKmh, accuracy)
        if (results.isEmpty()) return
        val vehicle = currentVehicleLabel(time)
        results.forEach { r ->
            runCatching { sprintStore.add(SprintCsv.Record(vehicle, r)) }
        }
        _sprintSaved.value = time
    }

    /** Vehiculul de acum, pentru istoricul curselor: motocicleta aleasa sau camionul. */
    private suspend fun currentVehicleLabel(time: Long): String {
        val lastMoto = trackerLock.withLock { tracker.lastMotoMinute }
        val dao = db.vehicleMarkDao()
        return if (lastMoto != null && time - lastMoto <= 3 * 60_000L) {
            dao.latest(VehicleMark.MOTO)?.takeIf { time - it.timeUtc <= 2 * 3_600_000L }?.label ?: "Moto"
        } else {
            dao.latest(VehicleMark.TRUCK)?.label ?: prefs.lastPlate.ifBlank { "Camion" }
        }
    }

    /**
     * Tact independent de sosirea pozitiilor.
     *
     * La fiecare tact se decid minutele incheiate, se scrie semnul de viata al
     * serviciului si se recalculeaza avertizarile. Daca semnalul se pierde,
     * minutele se decid oricum, dupa fereastra de asteptare a detectarii.
     */
    private suspend fun runTicker() {
        while (scope.isActive) {
            delay(TICK_INTERVAL_MS)
            val now = System.currentTimeMillis()
            prefs.serviceHeartbeat = now
            trackerLock.withLock { tracker.onTick(now) }.forEach { applyTransition(it) }
            if (trackerLock.withLock { gpsStall.check(now) }) contextNotifier.warnGpsStalled()
            trackerLock.withLock { tracker.takeMotoStart() }?.let { start ->
                contextNotifier.askMoto(start, prefs.motoNames)
            }
            updateNotification()
            evaluateWarnings()
        }
    }

    private suspend fun applyTransition(transition: MinuteTracker.Transition) {
        val at = Instant.ofEpochMilli(transition.atMillis)
        events.append(factory.statusChanged(transition.newState, at, ActivitySource.GPS))
        _currentStatus.value = transition.newState
        _statusSince.value = at
        updateNotification()
        evaluateWarnings()
    }

    private fun resolveSpeedKmh(location: Location): Double = when {
        location.hasSpeed() -> location.speed * 3.6
        lastLocation != null -> {
            val prev = lastLocation!!
            val seconds = (location.time - prev.time) / 1000.0
            if (seconds > 0) prev.distanceTo(location) / seconds * 3.6 else 0.0
        }
        else -> 0.0
    }

    // ---------------------------------------------------------------- avertizari

    /**
     * Recalculeaza situatia de conformitate si emite avertizarile devenite valabile.
     *
     * Se executa in serviciu, nu in interfata, pentru ca avertizarile trebuie sa
     * ajunga la sofer si cu aplicatia inchisa (CF17) — exact situatia in care ii
     * sunt cele mai utile.
     */
    private suspend fun evaluateWarnings() {
        val now = Instant.now()
        val recent = events.since(engine.requiredWindow(now))
        val activities = ActivityProjector.project(recent, now)
        val state = engine.evaluate(activities, carriedOver, now)
        notifications.process(WarningEvaluator.evaluate(state), now)
    }

    // -------------------------------------------------------------- notificarea

    private fun updateNotification() {
        val since = _statusSince.value ?: return
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(
            NOTIFICATION_ID,
            buildNotification(_currentStatus.value, Duration.between(since, Instant.now()))
        )
    }

    private fun buildNotification(status: DriverStatus, elapsed: Duration): Notification {
        val title = when (status) {
            DriverStatus.DRIVING -> "Conduc"
            DriverStatus.WORK -> "Alta munca"
            DriverStatus.AVAILABILITY -> "Disponibil"
            DriverStatus.REST -> "Repaus"
        }
        val minutes = elapsed.coerceAtLeast(Duration.ZERO).toMinutes()
        val mode = _effectiveMode.value?.let { " · GPS ${it.label}" } ?: ""
        val text = "De %d h %02d min".format(minutes / 60, minutes % 60) + mode

        val pendingIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, TahoApplication.CHANNEL_ID)
            .setContentTitle(title)
            .setContentText(text)
            .setSmallIcon(R.drawable.ic_stat_truck)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .setSilent(true)
            .build()
    }

    companion object {
        private const val NOTIFICATION_ID = 1001

        /** Ritmul evaluarii independente de esantioane. */
        private const val TICK_INTERVAL_MS = 30_000L

        /** Precizia minima pentru regulile de loc (acasa, parcare). */
        private const val CONTEXT_ACCURACY_METERS = 50.0

        /** Cat trebuie sa stai in raza unui loc ca sa se considere sosire. */
        private const val CONTEXT_DWELL_MS = 60_000L

        /** Sosirea la camion conteaza ca venita cu motocicleta daca ultimul minut de moto e atat de recent. */
        private const val ARRIVAL_BY_MOTO_MS = 20 * 60_000L

        /** Cel mult o intrebare „ai ajuns la camion?” la atatea ore. */
        private const val TRUCK_PROMPT_GAP_MS = 6 * 3_600_000L

        private val _sprintSaved = MutableStateFlow(0L)
        /** Momentul ultimei curse salvate de modul 0–100 permanent; interfata reincarca istoricul. */
        val sprintSaved: StateFlow<Long> = _sprintSaved

        /** Peste aceasta eroare, pozitia nu se salveaza deloc. */
        private const val MAX_STORED_ACCURACY_METERS = 50f


        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning

        private val _currentStatus = MutableStateFlow(DriverStatus.REST)
        val currentStatus: StateFlow<DriverStatus> = _currentStatus

        private val _statusSince = MutableStateFlow<Instant?>(null)

        private val _effectiveMode = MutableStateFlow<GpsMode?>(null)
        /** Modul aplicat efectiv; null cat timp serviciul nu ruleaza. */
        val effectiveMode: StateFlow<GpsMode?> = _effectiveMode

        private val _batteryPct = MutableStateFlow<Int?>(null)
        val batteryLevel: StateFlow<Int?> = _batteryPct

        private val _charging = MutableStateFlow(false)
        val isCharging: StateFlow<Boolean> = _charging

        private val manualOverrides = MutableSharedFlow<DriverStatus>(extraBufferCapacity = 8)

        /** Anunta serviciul ca soferul a ales manual o alta stare (CF4). */
        fun notifyManualStatus(status: DriverStatus) {
            manualOverrides.tryEmit(status)
        }

        fun start(context: Context) {
            context.startForegroundService(Intent(context, TrackingService::class.java))
        }

        fun stop(context: Context) {
            AppPreferences(context).trackingDesired = false
            TrackingWatchdog.cancel(context)
            context.stopService(Intent(context, TrackingService::class.java))
        }
    }
}
