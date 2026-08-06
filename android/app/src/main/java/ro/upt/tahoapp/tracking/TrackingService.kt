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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import ro.upt.tahoapp.MainActivity
import ro.upt.tahoapp.TahoApplication
import ro.upt.tahoapp.data.AppDatabase
import ro.upt.tahoapp.data.LocationPoint
import ro.upt.tahoapp.data.Segment
import ro.upt.tahoapp.data.SegmentType
import ro.upt.tahoapp.data.durationMs
import ro.upt.tahoapp.data.segmentType

/**
 * Serviciu de tip foreground care primeste pozitiile de la Location API,
 * le salveaza si construieste perioadele de condus / repaus.
 *
 * Atribuirea statisticilor (distanta, viteza maxima) este intarziata deliberat:
 * pana la confirmarea unei tranzitii nu se stie carui segment ii apartin
 * punctele din fereastra de confirmare. Ele sunt tinute intr-un tampon si
 * repartizate abia dupa ce decizia este luata.
 */
class TrackingService : Service() {

    private data class Sample(val time: Long, val distanceMeters: Double, val speedKmh: Double)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var client: FusedLocationProviderClient
    private lateinit var db: AppDatabase

    private val tracker = SegmentTracker()
    private val buffer = mutableListOf<Sample>()

    private var openSegment: Segment? = null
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
        client = LocationServices.getFusedLocationProviderClient(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(NOTIFICATION_ID, buildNotification(SegmentType.REST, 0))
        _isRunning.value = true

        scope.launch {
            openSegment = db.segmentDao().getOpenSegment()
                ?: openNewSegment(SegmentType.REST, System.currentTimeMillis())
        }

        startLocationUpdates()
        return START_STICKY
    }

    override fun onDestroy() {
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
        // Se ignora pozitiile prea imprecise (tuneluri, parcari subterane).
        if (location.hasAccuracy() && location.accuracy > MAX_ACCURACY_METERS) return

        val time = System.currentTimeMillis()
        val speedKmh = resolveSpeedKmh(location)
        val stepMeters = lastLocation?.distanceTo(location)?.toDouble() ?: 0.0
        lastLocation = location

        scope.launch {
            buffer += Sample(time, stepMeters, speedKmh)

            val transition = tracker.onSample(time, speedKmh)

            if (transition != null) {
                // Punctele dinainte de tranzitie apartin segmentului care se incheie.
                flushBuffer(before = transition.atMillis)
                val previous = openSegment
                closeSegment(previous, transition.atMillis)

                val next = openNewSegment(transition.newState, transition.atMillis)
                openSegment = next

                // Punctele deja salvate in fereastra de confirmare trec pe noul segment.
                if (previous != null) {
                    db.locationPointDao().reassign(previous.id, next.id, transition.atMillis)
                }
            } else {
                // Punctele mai vechi decat fereastra de confirmare nu mai pot fi reatribuite.
                flushBuffer(before = time - SegmentTracker.STOP_CONFIRM_MS)
            }

            db.locationPointDao().insert(
                LocationPoint(
                    timeUtc = time,
                    latitude = location.latitude,
                    longitude = location.longitude,
                    speedKmh = speedKmh,
                    accuracyMeters = if (location.hasAccuracy()) location.accuracy else -1f,
                    altitude = if (location.hasAltitude()) location.altitude else 0.0,
                    bearing = if (location.hasBearing()) location.bearing else -1f,
                    segmentId = openSegment?.id
                )
            )

            updateNotification()
        }
    }

    /** Adauga la segmentul curent statisticile punctelor anterioare momentului dat. */
    private suspend fun flushBuffer(before: Long) {
        val due = buffer.filter { it.time < before }
        if (due.isEmpty()) return
        buffer.removeAll(due)

        val current = openSegment ?: return
        val updated = current.copy(
            distanceMeters = current.distanceMeters + due.sumOf { it.distanceMeters },
            maxSpeedKmh = maxOf(current.maxSpeedKmh, due.maxOf { it.speedKmh }),
            pointCount = current.pointCount + due.size
        )
        db.segmentDao().update(updated)
        openSegment = updated
    }

    /**
     * Viteza raportata de GPS poate lipsi pe unele dispozitive;
     * in acest caz se calculeaza din distanta parcursa intre doua pozitii.
     */
    private fun resolveSpeedKmh(location: Location): Double = when {
        location.hasSpeed() -> location.speed * 3.6
        lastLocation != null -> {
            val prev = lastLocation!!
            val seconds = (location.time - prev.time) / 1000.0
            if (seconds > 0) prev.distanceTo(location) / seconds * 3.6 else 0.0
        }
        else -> 0.0
    }

    private suspend fun openNewSegment(type: SegmentType, startUtc: Long): Segment {
        val segment = Segment(type = type.name, startUtc = startUtc)
        val id = db.segmentDao().insert(segment)
        return segment.copy(id = id)
    }

    private suspend fun closeSegment(segment: Segment?, endUtc: Long) {
        if (segment == null) return
        db.segmentDao().update(segment.copy(endUtc = endUtc))
    }

    private fun updateNotification() {
        val segment = openSegment ?: return
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(
            NOTIFICATION_ID,
            buildNotification(segment.segmentType(), segment.durationMs())
        )
    }

    private fun buildNotification(type: SegmentType, durationMs: Long): Notification {
        val title = if (type == SegmentType.DRIVING) "Conduc" else "Repaus"
        val minutes = durationMs / 60_000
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

        fun start(context: Context) {
            context.startForegroundService(Intent(context, TrackingService::class.java))
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, TrackingService::class.java))
        }
    }
}
