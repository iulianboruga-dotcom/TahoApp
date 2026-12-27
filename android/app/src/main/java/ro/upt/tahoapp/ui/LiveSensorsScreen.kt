package ro.upt.tahoapp.ui

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import ro.upt.tahoapp.tracking.TrackingService
import java.util.Locale
import kotlin.math.sqrt

/**
 * Ce citesc senzorii acum: GPS (viteza, precizie, sateliti, puterea semnalului),
 * accelerometru, giroscop, bateria si starea detectata. Util pentru a vedea pe
 * loc, de exemplu, daca in cabina se pierd satelitii sau doar semnalul lor scade.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LiveSensorsScreen(viewModel: MainViewModel) {
    val live = rememberLiveSensors()
    BackHandler { viewModel.selectTab(MainViewModel.Tab.TAHOGRAF) }
    val context = LocalContext.current
    val status by TrackingService.currentStatus.collectAsState()
    val running by TrackingService.isRunning.collectAsState()
    var battery by remember { mutableStateOf(readBattery(context)) }

    LaunchedEffect(Unit) {
        while (true) { battery = readBattery(context); delay(5_000) }
    }

    Scaffold(topBar = { TopAppBar(title = { Text("Senzori") }) }) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp).verticalScroll(rememberScrollState())
        ) {
            val l = live.location
            Block("GPS") {
                Value("Viteza", l?.takeIf { it.hasSpeed() }?.let { f1(it.speed * 3.6) + " km/h" })
                Value("Precizie", l?.takeIf { it.hasAccuracy() }?.let { f1(it.accuracy.toDouble()) + " m" })
                Value("Altitudine", l?.takeIf { it.hasAltitude() }?.let { f1(it.altitude) + " m" })
                Value("Directie", l?.takeIf { it.hasBearing() }?.let { String.format(Locale.US, "%.0f°", it.bearing) })
                Value("Frecventa", String.format(Locale.US, "%.1f pozitii/s", live.gpsHz))
                Value("Sateliti folositi / vazuti", "${live.satellitesUsed} / ${live.satellitesVisible}")
                Value("Semnal (cei mai buni 4)", live.signalTop4.takeIf { !it.isNaN() }?.let { String.format(Locale.US, "%.0f dB-Hz", it) })
                Text(
                    "Peste 35 dB-Hz semnalul e bun; sub 25 pozitia devine nesigura. Daca vezi multi sateliti " +
                        "cu semnal slab, ceva il acopera sau il bruiaza; daca nu vezi deloc, GPS-ul e oprit.",
                    style = MaterialTheme.typography.bodySmall
                )
                if (live.permissionMissing) Text("Lipseste permisiunea de localizare.", color = MaterialTheme.colorScheme.error)
            }

            Block("Accelerometru (m/s²)") {
                val a = live.accel
                Value("x / y / z", String.format(Locale.US, "%.2f / %.2f / %.2f", a[0], a[1], a[2]))
                Value("|a|", f2(sqrt((a[0] * a[0] + a[1] * a[1] + a[2] * a[2]).toDouble())))
                Value("Citiri pe secunda", "${live.accelHz}")
                Text("Vibratie: |a| − g, ultimele 20 s", style = MaterialTheme.typography.bodySmall)
                Sparkline(live.vibrationHistory, symmetric = true, color = MaterialTheme.colorScheme.primary)
            }

            Block("Giroscop (°/s)") {
                val g = live.gyro
                val d = { v: Float -> Math.toDegrees(v.toDouble()) }
                Value("x / y / z", String.format(Locale.US, "%.2f / %.2f / %.2f", d(g[0]), d(g[1]), d(g[2])))
                Value("|ω|", f2(Math.toDegrees(sqrt((g[0] * g[0] + g[1] * g[1] + g[2] * g[2]).toDouble()))))
                Text(
                    "Rotatie, ultimele 20 s. Pe masa ~0,05 °/s; motor la ralanti ~1; camion in mers 1–4; motocicleta peste 10.",
                    style = MaterialTheme.typography.bodySmall
                )
                Sparkline(live.rotationHistory, symmetric = false, color = MaterialTheme.colorScheme.tertiary)
            }

            Block("Telefon si detectare") {
                Value("Baterie", battery.first?.let { "$it%" + if (battery.third) " (la incarcat)" else "" })
                Value("Temperatura bateriei", battery.second?.let { String.format(Locale.US, "%.1f °C", it) })
                Value("Monitorizare", if (running) "pornita" else "oprita")
                Value("Stare detectata", status.name)
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun Block(title: String, content: @Composable () -> Unit) {
    Card(Modifier.fillMaxWidth().padding(top = 12.dp)) {
        Column(Modifier.padding(12.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            content()
        }
    }
}

@Composable
private fun Value(label: String, value: String?) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Text(label, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Text(value ?: "—", fontFamily = FontFamily.Monospace)
    }
}

/** Linie simpla; scara se potriveste valorilor afisate. */
@Composable
private fun Sparkline(values: List<Float>, symmetric: Boolean, color: Color) {
    val axis = MaterialTheme.colorScheme.outlineVariant
    Canvas(Modifier.fillMaxWidth().height(80.dp).padding(vertical = 4.dp)) {
        if (values.size < 2) return@Canvas
        val maxAbs = values.maxOf { kotlin.math.abs(it) }.coerceAtLeast(if (symmetric) 0.2f else 0.5f)
        val lo = if (symmetric) -maxAbs else 0f
        val hi = maxAbs
        fun y(v: Float) = size.height * (1 - (v - lo) / (hi - lo))
        if (symmetric) drawLine(axis, Offset(0f, y(0f)), Offset(size.width, y(0f)))
        val step = size.width / (values.size - 1)
        val path = Path()
        values.forEachIndexed { i, v -> if (i == 0) path.moveTo(0f, y(v)) else path.lineTo(i * step, y(v)) }
        drawPath(path, color, style = Stroke(width = 2.dp.toPx()))
    }
}

private fun f1(v: Double) = String.format(Locale.US, "%.1f", v)
private fun f2(v: Double) = String.format(Locale.US, "%.2f", v)

/** Nivelul (%), temperatura (°C) si incarcarea, din ultima stare anuntata a bateriei. */
private fun readBattery(context: Context): Triple<Int?, Double?, Boolean> {
    val i: Intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        ?: return Triple(null, null, false)
    val level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
    val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
    val temp = i.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
    return Triple(
        if (level >= 0 && scale > 0) level * 100 / scale else null,
        if (temp != Int.MIN_VALUE) temp / 10.0 else null,
        i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
    )
}
