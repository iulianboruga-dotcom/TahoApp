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
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import ro.upt.tahoapp.MainActivity
import ro.upt.tahoapp.TahoApplication
import ro.upt.tahoapp.data.AppDatabase
import ro.upt.tahoapp.data.LocationPoint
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
 * Fata de varianta anterioara, serviciul nu mai deschide si nu mai inchide
 * perioade: adauga un singur eveniment la fiecare tranzitie confirmata.
 * Perioadele rezulta din parcurgerea jurnalului, deci nu exista nicio
 * operatie de modificare (decizia DA-7).
 */
class TrackingService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var client: FusedLocationProviderClient
    private lateinit var db: AppDatabase
    private lateinit var events: RoomEventRepository
    private lateinit var factory: EventFactory

    private val tracker = SegmentTracker()
    private val engine = RuleEngine561()
    private var carriedOver = CarriedOverHours.NONE
    private lateinit var notifications: NotificationScheduler
    private var lastLocation: Location? = null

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
        notifications = NotificationScheduler(this)
        client = LocationServices.getFusedLocationProviderClient(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(NOTIFICATION_ID, buildNotification(DriverStatus.REST, Duration.ZERO))
        _isRunning.value = true

        scope.launch {
            // Starea curenta se reia din jurnal; daca nu exista niciun
            // eveniment, tura incepe in repaus.
            val last = events.lastStatusEvent()
            val status = (last?.payload as? EventPayload.StatusChanged)?.status
            if (status == null) {
                events.append(
                    factory.statusChanged(DriverStatus.REST, Instant.now(), ActivitySource.GPS)
                )
                _currentStatus.value = DriverStatus.REST
                _statusSince.value = Instant.now()
            } else {
                _currentStatus.value = status
                _statusSince.value = last.occurredAt
            }

            // Orele declarate de sofer inaintea instalarii (CF28-CF32) se
            // regasesc in jurnal si trebuie incluse in contoarele saptamanale.
            events.since(engine.requiredWindow(Instant.now()))
                .lastOrNull { it.type == EventType.HISTORY_DECLARED }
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

        // Starea aleasa manual de sofer trebuie sa alinieze si automatul de
        // detectare: altfel acesta ar crede in continuare ca soferul conduce
        // si ar emite o tranzitie catre repaus peste cinci minute, anuland
        // alegerea utilizatorului.
        scope.launch {
            manualOverrides.collect { status ->
                tracker.overrideState(status)
                _currentStatus.value = status
                _statusSince.value = Instant.now()
                updateNotification()
            }
        }

        startLocationUpdates()
        return START_STICKY
    }

    override fun onDestroy() {
        notifications.reset()
        client.removeLocationUpdates(callback)
        _isRunning.value = false
        scope.cancel()
        super.onDestroy()
    }

    private fun startLocationUpdates() {
        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, UPDATE_INTERVAL_MS)
            .setMinUpdateIntervalMillis(MIN_UPDATE_INTERVAL_MS)
            .setWaitForAccurateLocation(false)
            .build()

        try {
            client.requestLocationUpdates(request, callback, mainLooper)
        } catch (e: SecurityException) {
            stopSelf()
        }
    }

    private fun handleLocation(location: Location) {
        if (location.hasAccuracy() && location.accuracy > MAX_ACCURACY_METERS) return

        val time = System.currentTimeMillis()
        val speedKmh = resolveSpeedKmh(location)
        val stepMeters = lastLocation?.distanceTo(location)?.toDouble() ?: 0.0
        lastLocation = location

        scope.launch {
            val transition = tracker.onSample(time, speedKmh)

            if (transition != null) {
                // Momentul consemnat este cel in care a inceput conditia,
                // nu cel in care s-a confirmat.
                val at = Instant.ofEpochMilli(transition.atMillis)
                events.append(factory.statusChanged(transition.newState, at, ActivitySource.GPS))
                _currentStatus.value = transition.newState
                _statusSince.value = at
            }

            db.locationPointDao().insert(
                LocationPoint(
                    timeUtc = time,
                    latitude = location.latitude,
                    longitude = location.longitude,
                    speedKmh = speedKmh,
                    stepMeters = stepMeters,
                    accuracyMeters = if (location.hasAccuracy()) location.accuracy else -1f,
                    altitude = if (location.hasAltitude()) location.altitude else 0.0,
                    bearing = if (location.hasBearing()) location.bearing else -1f
                )
            )

            updateNotification()
            evaluateWarnings()
        }
    }

    /**
     * Recalculeaza situatia de conformitate si emite avertizarile care au
     * devenit valabile.
     *
     * Se executa in serviciu, nu in interfata, pentru ca avertizarile trebuie
     * sa ajunga la sofer si cu aplicatia inchisa (CF17) — exact situatia in
     * care ii sunt cele mai utile.
     */
    private suspend fun evaluateWarnings() {
        val now = Instant.now()
        val recent = events.since(engine.requiredWindow(now))
        val activities = ActivityProjector.project(recent, now)
        val state = engine.evaluate(activities, carriedOver, now)
        notifications.process(WarningEvaluator.evaluate(state))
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
        val minutes = elapsed.toMinutes()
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
        private const val UPDATE_INTERVAL_MS = 10_000L
        private const val MIN_UPDATE_INTERVAL_MS = 5_000L
        private const val MAX_ACCURACY_METERS = 50f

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
            context.stopService(Intent(context, TrackingService::class.java))
        }
    }
}
