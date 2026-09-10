package ro.upt.tahoapp.tracking

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.location.Location
import android.os.IBinder
import androidx.core.app.NotificationCompat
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import ro.upt.tahoapp.MainActivity
import ro.upt.tahoapp.TahoApplication
import ro.upt.tahoapp.data.AppDatabase
import ro.upt.tahoapp.data.LocationPoint
import ro.upt.tahoapp.data.local.AppPreferences
import ro.upt.tahoapp.data.local.DeviceId
import ro.upt.tahoapp.data.local.EventFactory
import ro.upt.tahoapp.data.local.RoomEventRepository
import ro.upt.tahoapp.domain.detection.SegmentTracker
import ro.upt.tahoapp.domain.model.ActivitySource
import ro.upt.tahoapp.domain.model.CarriedOverHours
import ro.upt.tahoapp.domain.model.DriverStatus
import ro.upt.tahoapp.domain.model.EventPayload
import ro.upt.tahoapp.domain.model.EventType
import ro.upt.tahoapp.domain.notifications.WarningEvaluator
import ro.upt.tahoapp.domain.projection.ActivityProjector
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
 */
class TrackingService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var client: FusedLocationProviderClient
    private lateinit var db: AppDatabase
    private lateinit var events: RoomEventRepository
    private lateinit var factory: EventFactory
    private lateinit var prefs: AppPreferences
    private lateinit var notifications: NotificationScheduler

    private val tracker = SegmentTracker()
    private val engine = RuleEngine561()
    private var carriedOver = CarriedOverHours.NONE
    private var lastLocation: Location? = null

    /** Intervalul aplicat in acest moment; se schimba odata cu starea. */
    private var appliedIntervalMs = DRIVING_INTERVAL_MS

    private val callback = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            result.lastLocation?.let { handleLocation(it) }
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
        client = LocationServices.getFusedLocationProviderClient(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(NOTIFICATION_ID, buildNotification(DriverStatus.REST, Duration.ZERO))
        _isRunning.value = true
        prefs.trackingDesired = true
        TrackingWatchdog.schedule(this)

        scope.launch {
            restoreFromJournal()
            startLocationUpdates(appliedIntervalMs)
            runTicker()
        }

        scope.launch {
            manualOverrides.collect { status ->
                tracker.overrideState(status)
                _currentStatus.value = status
                _statusSince.value = Instant.now()
                applyIntervalFor(status)
                updateNotification()
            }
        }

        return START_STICKY
    }

    override fun onDestroy() {
        client.removeLocationUpdates(callback)
        _isRunning.value = false
        scope.cancel()
        super.onDestroy()
    }

    // ------------------------------------------------------------- initializare

    /**
     * Reia starea din jurnal si **aliniaza automatul de detectare la ea**.
     *
     * Pasul al doilea este esential. Fara el, automatul porneste din repaus in
     * timp ce jurnalul spune ca soferul conduce; din acel moment cele doua nu mai
     * sunt de acord, tranzitiile nu se mai emit, iar perioada ramane deschisa la
     * nesfarsit. Pe zece zile de functionare, cu paisprezece reporniri impuse de
     * sistem, efectul a fost o zi de conducere deschisa patru zile si jumatate.
     */
    private suspend fun restoreFromJournal() {
        val recent = events.since(engine.requiredWindow(Instant.now()))

        val lastStatus = recent.lastOrNull { it.type == EventType.STATUS_CHANGED }
        val status = (lastStatus?.payload as? EventPayload.StatusChanged)?.status

        if (status == null) {
            val now = Instant.now()
            events.append(factory.statusChanged(DriverStatus.REST, now, ActivitySource.GPS))
            applyState(DriverStatus.REST, now)
        } else {
            applyState(status, lastStatus.occurredAt)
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

    private fun applyState(status: DriverStatus, since: Instant) {
        tracker.overrideState(status)
        _currentStatus.value = status
        _statusSince.value = since
        applyIntervalFor(status)
    }

    // ------------------------------------------------------------------- pozitii

    private fun startLocationUpdates(intervalMs: Long) {
        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, intervalMs)
            .setMinUpdateIntervalMillis(intervalMs / 2)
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
     * Interval adaptiv: des in timpul condusului, rar in repaus.
     *
     * In repaus nu se pierde nimic — o schimbare de stare cere oricum un minut de
     * miscare sustinuta pentru a fi confirmata — dar se economiseste baterie.
     */
    private fun applyIntervalFor(status: DriverStatus) {
        val wanted = if (status == DriverStatus.DRIVING) DRIVING_INTERVAL_MS else RESTING_INTERVAL_MS
        if (wanted != appliedIntervalMs) startLocationUpdates(wanted)
    }

    private fun handleLocation(location: Location) {
        val accuracy = if (location.hasAccuracy()) location.accuracy else Float.MAX_VALUE
        if (accuracy > MAX_STORED_ACCURACY_METERS) return

        val time = System.currentTimeMillis()
        val speedKmh = resolveSpeedKmh(location)
        val stepMeters = lastLocation?.distanceTo(location)?.toDouble() ?: 0.0
        lastLocation = location

        scope.launch {
            db.locationPointDao().insert(
                LocationPoint(
                    timeUtc = time,
                    latitude = location.latitude,
                    longitude = location.longitude,
                    speedKmh = speedKmh,
                    stepMeters = stepMeters,
                    accuracyMeters = accuracy,
                    altitude = if (location.hasAltitude()) location.altitude else 0.0,
                    bearing = if (location.hasBearing()) location.bearing else -1f
                )
            )

            // Pozitiile imprecise se pastreaza, dar nu influenteaza starea:
            // o masuratoare in care nu ai incredere e mai rea decat lipsa ei.
            if (accuracy <= MAX_DECISION_ACCURACY_METERS) {
                tracker.onSample(time, speedKmh)?.let { applyTransition(it) }
            }

            updateNotification()
            evaluateWarnings()
        }
    }

    /**
     * Tact independent de sosirea pozitiilor.
     *
     * Fara el, conditia de oprire se evalueaza doar cand vine un esantion nou.
     * Cand semnalul se pierde — au fost masurate paisprezece intreruperi, cinci
     * ore in total — nu se evalueaza nimic, iar perioada ramane deschisa desi
     * vehiculul stationeaza de mult.
     */
    private suspend fun runTicker() {
        while (scope.isActive) {
            delay(TICK_INTERVAL_MS)
            tracker.onTick(System.currentTimeMillis())?.let { applyTransition(it) }
            updateNotification()
            evaluateWarnings()
        }
    }

    private suspend fun applyTransition(transition: SegmentTracker.Transition) {
        val at = Instant.ofEpochMilli(transition.atMillis)
        events.append(factory.statusChanged(transition.newState, at, ActivitySource.GPS))
        _currentStatus.value = transition.newState
        _statusSince.value = at
        applyIntervalFor(transition.newState)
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
        val text = "De %d h %02d min".format(minutes / 60, minutes % 60)

        val pendingIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, TahoApplication.CHANNEL_ID)
            .setContentTitle(title)
            .setContentText(text)
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .setSilent(true)
            .build()
    }

    companion object {
        private const val NOTIFICATION_ID = 1001

        /** Interval de solicitare a pozitiei in timpul condusului. */
        private const val DRIVING_INTERVAL_MS = 10_000L

        /** Interval in repaus: mai rar, pentru economie de baterie. */
        private const val RESTING_INTERVAL_MS = 30_000L

        /** Ritmul evaluarii independente de esantioane. */
        private const val TICK_INTERVAL_MS = 30_000L

        /** Peste aceasta eroare, pozitia nu se salveaza deloc. */
        private const val MAX_STORED_ACCURACY_METERS = 50f

        /** Peste aceasta eroare, pozitia se salveaza dar nu influenteaza starea. */
        private const val MAX_DECISION_ACCURACY_METERS = 25f

        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning

        private val _currentStatus = MutableStateFlow(DriverStatus.REST)
        val currentStatus: StateFlow<DriverStatus> = _currentStatus

        private val _statusSince = MutableStateFlow<Instant?>(null)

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
