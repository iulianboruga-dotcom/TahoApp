package ro.upt.tahoapp.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ro.upt.tahoapp.domain.sprint.LaunchDetector
import ro.upt.tahoapp.domain.sprint.SprintMode
import ro.upt.tahoapp.domain.sprint.SprintResult
import ro.upt.tahoapp.domain.sprint.SprintTimer
import ro.upt.tahoapp.export.SprintCsv
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val VEHICLES = listOf("600", "125", "Camion", "Altul")
private val WHEN = DateTimeFormatter.ofPattern("dd.MM HH:mm", Locale.ROOT)

/**
 * Cronometru 0–60, 0–100 km/h, 100/201/402 m si franare 100–0, ca in aplicatiile
 * de performanta. Se armeaza cu „Pregatit”; cursa porneste singura la plecare
 * (accelerometru) si se opreste singura. Fiecare cursa se salveaza in istoric.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SprintScreen(viewModel: MainViewModel) {
    val live = rememberLiveSensors()
    val history by viewModel.sprints.collectAsState()

    var vehicle by rememberSaveable { mutableStateOf(VEHICLES.first()) }
    var mode by rememberSaveable { mutableStateOf(SprintMode.ACCELERATION) }
    var timer by remember { mutableStateOf<SprintTimer?>(null) }
    var timerState by remember { mutableStateOf<SprintTimer.State?>(null) }
    var lastResult by remember { mutableStateOf<SprintResult?>(null) }
    var failure by remember { mutableStateOf<String?>(null) }
    val detector = remember { LaunchDetector() }

    BackHandler { viewModel.selectTab(MainViewModel.Tab.TAHOGRAF) }

    DisposableEffect(live) {
        live.onAccelSample = { t, x, y, z ->
            val tm = timer
            if (tm != null && tm.state == SprintTimer.State.Ready) {
                detector.onAccel(t, x.toDouble(), y.toDouble(), z.toDouble())?.let {
                    tm.onLaunch(it)
                    detector.reset()          // o atingere a telefonului nu blocheaza o plecare reala ulterioara
                }
            }
        }
        live.onLocation = { t, l ->
            timer?.let { tm ->
                val before = tm.state
                tm.onSpeed(t, if (l.hasSpeed()) l.speed * 3.6 else 0.0, if (l.hasAccuracy()) l.accuracy.toDouble() else 99.0)
                val s = tm.state
                if (s == SprintTimer.State.Ready && before != SprintTimer.State.Ready) detector.reset()
                timerState = s
                when (s) {
                    is SprintTimer.State.Finished -> {
                        viewModel.saveSprint(vehicle, s.result)
                        lastResult = s.result
                        timer = null
                    }
                    is SprintTimer.State.Failed -> { failure = s.reason; timer = null }
                    else -> Unit
                }
            }
        }
        onDispose { live.onAccelSample = null; live.onLocation = null }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Sprint") },
                actions = { TextButton(onClick = { viewModel.exportSprints() }) { Text("Export CSV") } }
            )
        }
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp).verticalScroll(rememberScrollState())
        ) {
            // ---------------------------------------------------------- viteza
            val speed = live.location?.takeIf { it.hasSpeed() }?.speed?.times(3.6f) ?: 0f
            Text(
                String.format(Locale.US, "%.0f", speed),
                fontSize = 72.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace,
                modifier = Modifier.align(Alignment.CenterHorizontally)
            )
            Text("km/h", modifier = Modifier.align(Alignment.CenterHorizontally))
            Text(
                gpsLine(live),
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 4.dp)
            )
            if (live.permissionMissing) {
                Text("Lipseste permisiunea de localizare.", color = MaterialTheme.colorScheme.error)
            }

            // ---------------------------------------------------------- alegeri
            val idle = timer == null
            Row(
                Modifier.horizontalScroll(rememberScrollState()).padding(top = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(selected = mode == SprintMode.ACCELERATION, enabled = idle,
                    onClick = { mode = SprintMode.ACCELERATION }, label = { Text("Acceleratie 0–100") })
                FilterChip(selected = mode == SprintMode.BRAKING, enabled = idle,
                    onClick = { mode = SprintMode.BRAKING }, label = { Text("Franare 100–0") })
            }
            Row(
                Modifier.horizontalScroll(rememberScrollState()).padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                VEHICLES.forEach { v ->
                    FilterChip(selected = vehicle == v, enabled = idle, onClick = { vehicle = v }, label = { Text(v) })
                }
            }

            // ---------------------------------------------------------- comanda
            Text(
                statusText(timer, timerState, mode),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(top = 12.dp)
            )
            failure?.takeIf { timer == null }?.let {
                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
            if (timer == null) {
                Button(
                    onClick = {
                        failure = null
                        detector.reset()
                        timer = SprintTimer(mode).also { timerState = it.state }
                    },
                    modifier = Modifier.padding(top = 8.dp).fillMaxWidth()
                ) { Text("Pregatit") }
            } else {
                OutlinedButton(
                    onClick = { timer = null; timerState = null },
                    modifier = Modifier.padding(top = 8.dp).fillMaxWidth()
                ) { Text("Anuleaza") }
            }

            lastResult?.let { ResultCard(it, vehicle) }

            // ---------------------------------------------------------- istoric
            HorizontalDivider(Modifier.padding(top = 16.dp, bottom = 8.dp))
            Text("Istoric", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            if (history.isEmpty()) {
                Text("Nicio cursa inca.", style = MaterialTheme.typography.bodySmall)
            }
            val best = bestTimes(history)
            history.forEach { r -> HistoryRow(r, best, onDelete = { viewModel.deleteSprint(r.result.startMillis) }) }
            Spacer(Modifier.height(24.dp))
        }
    }
}

private fun gpsLine(live: LiveSensors): String {
    val acc = live.location?.takeIf { it.hasAccuracy() }?.accuracy
    val parts = mutableListOf(String.format(Locale.US, "GPS %.1f Hz", live.gpsHz))
    acc?.let { parts += String.format(Locale.US, "±%.0f m", it) }
    if (live.satellitesVisible > 0) parts += "${live.satellitesUsed}/${live.satellitesVisible} sateliti"
    return parts.joinToString(" · ")
}

private fun statusText(timer: SprintTimer?, s: SprintTimer.State?, mode: SprintMode): String = when {
    timer == null -> if (mode == SprintMode.ACCELERATION) "Opreste vehiculul si apasa Pregatit." else "Apasa Pregatit, apoi treci de 100 km/h."
    s == SprintTimer.State.WaitingForStop -> "Opreste vehiculul…"
    s == SprintTimer.State.Ready && mode == SprintMode.ACCELERATION -> "Gata. Pleaca cand vrei."
    s == SprintTimer.State.Ready -> "Accelereaza peste 100 km/h."
    s == SprintTimer.State.Above -> "Peste 100 km/h. Franeaza pana la oprire."
    s is SprintTimer.State.Running -> String.format(Locale.US, "%.1f s · %.0f km/h · %.0f m", s.elapsedS, s.speedKmh, s.distanceM)
    else -> ""
}

@Composable
private fun ResultCard(r: SprintResult, vehicle: String) {
    Card(Modifier.fillMaxWidth().padding(top = 12.dp)) {
        Column(Modifier.padding(12.dp)) {
            Text("Ultima cursa — $vehicle", style = MaterialTheme.typography.titleSmall)
            if (r.mode == SprintMode.ACCELERATION) {
                Big("0–100", r.timeTo(100))
                Big("0–60", r.timeTo(60))
                val splits = SprintTimer.SPEED_MARKS_KMH.filter { it != 60 && it != 100 }
                    .mapNotNull { k -> r.timeTo(k)?.let { "0–$k: ${s2(it)}" } }
                if (splits.isNotEmpty()) Text(splits.joinToString("   "), style = MaterialTheme.typography.bodySmall)
                SprintTimer.DISTANCE_MARKS_M.forEach { m ->
                    r.distance(m)?.let {
                        Text("$m m: ${s2(it.seconds)} la ${String.format(Locale.US, "%.0f", it.speedKmh)} km/h")
                    }
                }
            } else {
                Big("100–0", r.brakeSeconds)
                r.brakeDistanceM?.let { Text(String.format(Locale.US, "Distanta de franare: %.1f m", it)) }
            }
            Text(
                String.format(Locale.US, "Viteza maxima %.0f km/h · GPS %.1f Hz · start %s",
                    r.maxSpeedKmh, r.gpsHz, if (r.launchFromSensor) "din accelerometru" else "estimat din GPS"),
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
}

@Composable
private fun Big(label: String, seconds: Double?) {
    Row(verticalAlignment = Alignment.Bottom) {
        Text("$label  ", style = MaterialTheme.typography.titleMedium)
        Text(seconds?.let { s2(it) } ?: "—", fontSize = 32.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
    }
}

private fun s2(seconds: Double) = String.format(Locale.US, "%.2f s", seconds)

/** Cheia „vehicul + masuratoare” → cel mai bun timp. */
private fun bestTimes(history: List<SprintCsv.Record>): Map<String, Double> {
    val best = mutableMapOf<String, Double>()
    for (r in history) {
        mainMetric(r)?.let { (key, v) -> best[key] = minOf(best[key] ?: Double.MAX_VALUE, v) }
    }
    return best
}

private fun mainMetric(r: SprintCsv.Record): Pair<String, Double>? = when (r.result.mode) {
    SprintMode.ACCELERATION -> r.result.timeTo(100)?.let { "${r.vehicle}|0-100" to it }
        ?: r.result.timeTo(60)?.let { "${r.vehicle}|0-60" to it }
    SprintMode.BRAKING -> r.result.brakeSeconds?.let { "${r.vehicle}|100-0" to it }
}

@Composable
private fun HistoryRow(r: SprintCsv.Record, best: Map<String, Double>, onDelete: () -> Unit) {
    val res = r.result
    val (key, value) = mainMetric(r) ?: (null to null)
    val isBest = key != null && value != null && best[key] == value
    val label = key?.substringAfter('|')?.replace("-", "–") ?: "—"
    val extra = when (res.mode) {
        SprintMode.ACCELERATION -> listOfNotNull(
            res.timeTo(60)?.takeIf { label != "0–60" }?.let { "0–60 ${s2(it)}" },
            res.distance(402)?.let { "402 m ${s2(it.seconds)}" }
        ).joinToString(" · ")
        SprintMode.BRAKING -> res.brakeDistanceM?.let { String.format(Locale.US, "%.1f m", it) } ?: ""
    }
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(
                (if (isBest) "★ " else "") + "${r.vehicle} · $label " + (value?.let { s2(it) } ?: "—"),
                fontWeight = if (isBest) FontWeight.Bold else FontWeight.Normal
            )
            Text(
                WHEN.format(Instant.ofEpochMilli(res.startMillis).atZone(ZoneId.systemDefault())) +
                    (if (extra.isNotEmpty()) " · $extra" else ""),
                style = MaterialTheme.typography.bodySmall
            )
        }
        TextButton(onClick = onDelete) { Text("Sterge") }
    }
}
