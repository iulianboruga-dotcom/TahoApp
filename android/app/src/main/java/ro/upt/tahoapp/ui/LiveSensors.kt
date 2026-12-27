package ro.upt.tahoapp.ui

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.GnssStatus
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import kotlin.math.sqrt

/**
 * Citirile in timp real ale ecranelor Sprint si Senzori: GPS cat de des poate
 * telefonul, accelerometru, giroscop si starea satelitilor.
 *
 * Merge numai cat timp ecranul e deschis ([rememberLiveSensors]); serviciul de
 * monitorizare are cererile lui, separate. Valorile pentru afisare se
 * actualizeaza de ~10 ori pe secunda; [onAccelSample] si [onLocation] primesc
 * fiecare citire, cu momentul ei pe ceasul real (ms).
 */
class LiveSensors(private val context: Context) : SensorEventListener {

    // ------------------------------------------------------------ pentru afisare
    var location by mutableStateOf<Location?>(null)
        private set
    var gpsHz by mutableDoubleStateOf(0.0)
        private set
    var accel by mutableStateOf(floatArrayOf(0f, 0f, 0f))
        private set
    var gyro by mutableStateOf(floatArrayOf(0f, 0f, 0f))
        private set
    var accelHz by mutableIntStateOf(0)
        private set
    var satellitesVisible by mutableIntStateOf(0)
        private set
    var satellitesUsed by mutableIntStateOf(0)
        private set
    /** Media semnalului celor mai puternici 4 sateliti, dB-Hz; NaN fara date. */
    var signalTop4 by mutableDoubleStateOf(Double.NaN)
        private set
    var permissionMissing by mutableStateOf(false)
        private set

    /** |a| − g, medie pe 0,1 s, ultimele [HISTORY] valori (20 s). */
    val vibrationHistory = mutableStateListOf<Float>()
    /** |ω| in grade/s, medie pe 0,1 s, ultimele [HISTORY] valori. */
    val rotationHistory = mutableStateListOf<Float>()

    // ------------------------------------------------------------ pentru calcule
    var onAccelSample: ((Long, Float, Float, Float) -> Unit)? = null
    var onLocation: ((Long, Location) -> Unit)? = null

    private val sensors = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val locationManager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    private val fused = LocationServices.getFusedLocationProviderClient(context)
    private val fixTimes = ArrayDeque<Long>()

    private var windowStart = 0L
    private var vibSum = 0.0; private var vibN = 0
    private var rotSum = 0.0; private var rotN = 0
    private var accCountWindow = 0; private var accCountStart = 0L
    private var lastAccel = floatArrayOf(0f, 0f, 0f)
    private var lastGyro = floatArrayOf(0f, 0f, 0f)

    private val locationCallback = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            for (l in result.locations) {
                val wall = System.currentTimeMillis() -
                    (SystemClock.elapsedRealtimeNanos() - l.elapsedRealtimeNanos) / 1_000_000
                fixTimes.addLast(wall)
                while (fixTimes.size > 1 && fixTimes.first() < wall - RATE_WINDOW_MS) fixTimes.removeFirst()
                gpsHz = if (fixTimes.size > 1) (fixTimes.size - 1) * 1000.0 / (fixTimes.last() - fixTimes.first()) else 0.0
                location = l
                onLocation?.invoke(wall, l)
            }
        }
    }

    private val gnssCallback = object : GnssStatus.Callback() {
        override fun onSatelliteStatusChanged(status: GnssStatus) {
            var used = 0
            val cn0 = ArrayList<Float>(status.satelliteCount)
            for (i in 0 until status.satelliteCount) {
                if (status.usedInFix(i)) used++
                cn0 += status.getCn0DbHz(i)
            }
            satellitesVisible = status.satelliteCount
            satellitesUsed = used
            signalTop4 = if (cn0.isEmpty()) Double.NaN else cn0.sortedDescending().take(4).average()
        }
    }

    fun start() {
        sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)?.let {
            sensors.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME)
        }
        sensors.getDefaultSensor(Sensor.TYPE_GYROSCOPE)?.let {
            sensors.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME)
        }
        try {
            val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, FAST_INTERVAL_MS)
                .setMinUpdateIntervalMillis(0)
                .setWaitForAccurateLocation(false)
                .build()
            fused.requestLocationUpdates(request, locationCallback, Looper.getMainLooper())
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                locationManager.registerGnssStatusCallback(ContextCompat.getMainExecutor(context), gnssCallback)
            } else {
                @Suppress("DEPRECATION")
                locationManager.registerGnssStatusCallback(gnssCallback, Handler(Looper.getMainLooper()))
            }
        } catch (e: SecurityException) {
            permissionMissing = true
        }
    }

    fun stop() {
        sensors.unregisterListener(this)
        fused.removeLocationUpdates(locationCallback)
        runCatching { locationManager.unregisterGnssStatusCallback(gnssCallback) }
    }

    override fun onSensorChanged(event: SensorEvent) {
        val wall = System.currentTimeMillis() - (SystemClock.elapsedRealtimeNanos() - event.timestamp) / 1_000_000
        val v = event.values
        when (event.sensor.type) {
            Sensor.TYPE_ACCELEROMETER -> {
                lastAccel = floatArrayOf(v[0], v[1], v[2])
                vibSum += sqrt((v[0] * v[0] + v[1] * v[1] + v[2] * v[2]).toDouble()) - SensorManager.GRAVITY_EARTH
                vibN++
                accCountWindow++
                if (accCountStart == 0L) accCountStart = wall
                if (wall - accCountStart >= 1000) {
                    accelHz = accCountWindow
                    accCountWindow = 0; accCountStart = wall
                }
                onAccelSample?.invoke(wall, v[0], v[1], v[2])
            }
            Sensor.TYPE_GYROSCOPE -> {
                lastGyro = floatArrayOf(v[0], v[1], v[2])
                rotSum += Math.toDegrees(sqrt((v[0] * v[0] + v[1] * v[1] + v[2] * v[2]).toDouble()))
                rotN++
            }
        }
        if (windowStart == 0L) windowStart = wall
        if (wall - windowStart >= DISPLAY_MS) {
            accel = lastAccel
            gyro = lastGyro
            if (vibN > 0) push(vibrationHistory, (vibSum / vibN).toFloat())
            if (rotN > 0) push(rotationHistory, (rotSum / rotN).toFloat())
            vibSum = 0.0; vibN = 0; rotSum = 0.0; rotN = 0
            windowStart = wall
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private fun push(list: MutableList<Float>, v: Float) {
        list.add(v)
        while (list.size > HISTORY) list.removeAt(0)
    }

    companion object {
        /** Cererea „cat de des se poate”: majoritatea telefoanelor dau 1 Hz, unele 5–10 Hz. */
        const val FAST_INTERVAL_MS = 100L
        const val RATE_WINDOW_MS = 5_000L
        const val DISPLAY_MS = 100L
        const val HISTORY = 200
    }
}

/** [LiveSensors] pornit cat timp ecranul care il cere e afisat. */
@Composable
fun rememberLiveSensors(): LiveSensors {
    val context = LocalContext.current.applicationContext
    val live = remember { LiveSensors(context) }
    DisposableEffect(live) {
        live.start()
        onDispose { live.stop() }
    }
    return live
}
