package ro.upt.tahoapp.tracking

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import ro.upt.tahoapp.domain.sensors.SensorSecond
import ro.upt.tahoapp.domain.sensors.SensorWindow

/**
 * Colectarea accelerometrului si a giroscopului, redusa la agregate pe secunda.
 *
 * Senzorii se citesc la ~50 Hz (`SENSOR_DELAY_GAME`), pe un fir separat, ca
 * sa nu incarce firul principal. Fiecare secunda incheiata se preda apelantului
 * ca [SensorSecond]; esantioanele brute nu se pastreaza.
 *
 * Fiecare senzor se porneste separat, din setari. Colectarea merge si in
 * stationare: intrebarile despre motor pornit sau oprit se pot raspunde numai
 * cu date din stationare (docs/11, sectiunea 2.4).
 */
class SensorCollector(
    context: Context,
    private val onSecond: (SensorSecond) -> Unit
) : SensorEventListener {

    private val manager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val window = SensorWindow()
    private var thread: HandlerThread? = null

    var accelActive = false
        private set
    var gyroActive = false
        private set

    @Synchronized
    fun apply(accel: Boolean, gyro: Boolean) {
        if (accel == accelActive && gyro == gyroActive) return
        stop()
        if (!accel && !gyro) return

        val t = HandlerThread("tahoapp-senzori").also { it.start() }
        thread = t
        val handler = Handler(t.looper)
        if (accel) {
            manager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)?.let {
                accelActive = manager.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME, handler)
            }
        }
        if (gyro) {
            manager.getDefaultSensor(Sensor.TYPE_GYROSCOPE)?.let {
                gyroActive = manager.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME, handler)
            }
        }
    }

    @Synchronized
    fun stop() {
        manager.unregisterListener(this)
        synchronized(window) { window.flush() }?.let(onSecond)
        thread?.quitSafely()
        thread = null
        accelActive = false
        gyroActive = false
    }

    override fun onSensorChanged(event: SensorEvent) {
        // Marcajul evenimentului e masurat de la pornirea telefonului; se aduce la ora reala.
        val wall = System.currentTimeMillis() -
            (SystemClock.elapsedRealtimeNanos() - event.timestamp) / 1_000_000
        val v = event.values
        val closed = synchronized(window) {
            when (event.sensor.type) {
                Sensor.TYPE_ACCELEROMETER -> window.addAccel(wall, v[0].toDouble(), v[1].toDouble(), v[2].toDouble())
                Sensor.TYPE_GYROSCOPE -> window.addGyro(wall, v[0].toDouble(), v[1].toDouble(), v[2].toDouble())
                else -> null
            }
        }
        closed?.let(onSecond)
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}
