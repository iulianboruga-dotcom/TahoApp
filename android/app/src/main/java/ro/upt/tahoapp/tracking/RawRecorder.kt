package ro.upt.tahoapp.tracking

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.HandlerThread
import android.os.PowerManager
import android.os.SystemClock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import ro.upt.tahoapp.export.CsvExporter
import ro.upt.tahoapp.export.CsvFormat
import ro.upt.tahoapp.export.RawRecordingFormat
import java.io.File
import java.io.Writer
import java.time.Instant
import java.time.ZoneId

/**
 * Inregistrare bruta, de cel mult o jumatate de ora, a accelerometrului si giroscopului la frecventa
 * maxima permisa de telefon.
 *
 * Colectarea obisnuita ([SensorCollector]) ramane la ~50 Hz si pastreaza doar
 * agregate pe secunda. Pentru turatia motorului si alte frecvente mari e nevoie
 * de citirile brute, la sute de hertzi — prea mult pentru o zi intreaga, deci se
 * inregistreaza doar la cerere, cateva minute, cu o eticheta („600”, „Ralanti
 * camion”).
 *
 * Citirile se scriu direct in fisier, pe un fir separat; la sfarsit fisierul se
 * copiaza in `Descarcari/TahoApp`. Un wake lock partial tine procesorul pornit
 * pe durata inregistrarii, ca sa mearga si cu ecranul stins.
 *
 * Pe Android 12+ frecventele peste 200 Hz cer permisiunea
 * `HIGH_SAMPLING_RATE_SENSORS`, declarata in manifest (se acorda la instalare).
 */
object RawRecorder {

    sealed interface State {
        data object Idle : State
        data class Recording(
            val label: String,
            val startMs: Long,
            val durationS: Int,
            val accSamples: Long,
            val gyroSamples: Long
        ) : State
        data class Done(val fileName: String, val savedToDownloads: Boolean, val accHz: Int, val gyroHz: Int, val seconds: Int) : State
        data class Failed(val reason: String) : State
    }

    private const val TICK_MS = 500L

    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state

    private var session: Session? = null

    val isRecording: Boolean get() = session != null

    /** Porneste o inregistrare; nu face nimic daca una ruleaza deja. */
    @Synchronized
    fun start(context: Context, label: String, durationS: Int) {
        if (session != null) return
        val app = context.applicationContext
        val duration = RawRecordingFormat.clampDuration(durationS)
        try {
            session = Session(app, label, duration).also { it.begin() }
        } catch (e: Exception) {
            session = null
            _state.value = State.Failed(e.message ?: e.javaClass.simpleName)
        }
    }

    /** Opreste inainte de termen; ce s-a inregistrat se salveaza. */
    @Synchronized
    fun stop() {
        session?.requestStop()
    }

    @Synchronized
    private fun finished(s: Session, result: State) {
        if (session === s) session = null
        _state.value = result
    }

    private class Session(
        private val context: Context,
        private val label: String,
        private val durationS: Int
    ) : SensorEventListener {

        private val manager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        private val thread = HandlerThread("tahoapp-brut").also { it.start() }
        private val handler = Handler(thread.looper)
        private val start = Instant.now()
        private val startMs = start.toEpochMilli()
        /** Diferenta dintre ora reala si ceasul senzorilor (masurat de la pornirea telefonului). */
        private val wallOffsetMs = System.currentTimeMillis() - SystemClock.elapsedRealtimeNanos() / 1_000_000.0
        private val file = File(CsvExporter.exportDir(context), RawRecordingFormat.fileName(label, start, ZoneId.systemDefault()))
        private val writer: Writer = file.bufferedWriter(Charsets.UTF_8, 1 shl 16)
        private val wakeLock = (context.getSystemService(Context.POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "tahoapp:raw")

        private var firstNs = -1L
        private var accSamples = 0L
        private var gyroSamples = 0L
        private var closed = false

        private val tick = object : Runnable {
            override fun run() {
                if (closed) return
                publishProgress()
                handler.postDelayed(this, TICK_MS)
            }
        }

        fun begin() {
            writer.write(CsvFormat.BOM)
            writer.write(RawRecordingFormat.HEADER)
            writer.write("\n")
            wakeLock.acquire((durationS + 60) * 1000L)
            val acc = manager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
            val gyro = manager.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
            if (acc == null && gyro == null) {
                handler.post { finish("Telefonul nu are accelerometru sau giroscop") }
                return
            }
            // Perioada 0 = SENSOR_DELAY_FASTEST: cat de repede poate senzorul.
            acc?.let { manager.registerListener(this, it, 0, handler) }
            gyro?.let { manager.registerListener(this, it, 0, handler) }
            publishProgress()
            handler.postDelayed(tick, TICK_MS)
            handler.postDelayed({ finish(null) }, durationS * 1000L)
        }

        fun requestStop() {
            handler.post { finish(null) }
        }

        override fun onSensorChanged(event: SensorEvent) {
            if (closed) return
            val tag = when (event.sensor.type) {
                Sensor.TYPE_ACCELEROMETER -> { accSamples++; RawRecordingFormat.ACC }
                Sensor.TYPE_GYROSCOPE -> { gyroSamples++; RawRecordingFormat.GYRO }
                else -> return
            }
            if (firstNs < 0) firstNs = event.timestamp
            val wallMs = (wallOffsetMs + event.timestamp / 1_000_000.0).toLong()
            val elapsedS = (event.timestamp - firstNs) / 1e9
            val v = event.values
            writer.write(RawRecordingFormat.row(wallMs, elapsedS, tag, v[0], v[1], v[2]))
            writer.write("\n")
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

        private fun publishProgress() {
            _state.value = State.Recording(label, startMs, durationS, accSamples, gyroSamples)
        }

        /** Ruleaza pe firul inregistrarii; a doua chemare nu mai face nimic. */
        private fun finish(error: String?) {
            if (closed) return
            closed = true
            manager.unregisterListener(this)
            handler.removeCallbacksAndMessages(null)
            val seconds = ((System.currentTimeMillis() - startMs) / 1000.0).coerceAtLeast(0.001)
            val result = try {
                writer.close()
                if (error != null) {
                    State.Failed(error)
                } else {
                    val uri = CsvExporter.publishToDownloads(context, file)
                    // O jumatate de ora are ~100 MB: odata copiata in Descarcari, copia locala nu mai e tinuta.
                    if (uri != null) file.delete()
                    State.Done(
                        fileName = file.name,
                        savedToDownloads = uri != null,
                        accHz = RawRecordingFormat.rateHz(accSamples, seconds),
                        gyroHz = RawRecordingFormat.rateHz(gyroSamples, seconds),
                        seconds = Math.round(seconds).toInt()
                    )
                }
            } catch (e: Exception) {
                State.Failed(e.message ?: e.javaClass.simpleName)
            } finally {
                if (wakeLock.isHeld) wakeLock.release()
                thread.quitSafely()
            }
            finished(this, result)
        }
    }
}
