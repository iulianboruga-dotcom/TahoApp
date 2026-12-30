package ro.upt.tahoapp.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import ro.upt.tahoapp.domain.gps.BatteryPolicy
import ro.upt.tahoapp.domain.gps.GpsMode
import ro.upt.tahoapp.export.GpxFormat
import ro.upt.tahoapp.export.RawRecordingFormat
import ro.upt.tahoapp.tracking.RawRecorder
import java.util.Locale

/**
 * Setarile aplicatiei: modul GPS, intervalul fiecarui mod, pragul bateriei.
 *
 * Toate se salveaza imediat; serviciul le observa si reface cererea de pozitii
 * fara sa trebuiasca oprit.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(viewModel: MainViewModel) {
    val mode by viewModel.gpsMode.collectAsState()
    val intervals by viewModel.intervals.collectAsState()
    val threshold by viewModel.batteryThreshold.collectAsState()
    val effective by viewModel.effectiveMode.collectAsState()
    val battery by viewModel.batteryLevel.collectAsState()
    val charging by viewModel.isCharging.collectAsState()
    val isRunning by viewModel.isRunning.collectAsState()
    val accel by viewModel.sensorAccel.collectAsState()
    val gyro by viewModel.sensorGyro.collectAsState()

    // Inapoi, din Setari, duce la meniul Tahograf.
    BackHandler { viewModel.selectTab(MainViewModel.Tab.TAHOGRAF) }

    Scaffold(
        topBar = {
            TopAppBar(title = { Text("Setari") })
        }
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp)
                .verticalScroll(rememberScrollState())
        ) {
            Section("Mod GPS")
            Text(
                "Cat de des se cere pozitia. Se schimba numai de aici sau de pe ecranul principal.",
                style = MaterialTheme.typography.bodySmall
            )
            GpsMode.entries.forEach { m ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = mode == m, onClick = { viewModel.setGpsMode(m) })
                    Text("${m.label} — ${describe(intervals[m] ?: m.defaultIntervalMs)}")
                }
            }

            Section("Intervale")
            Text(
                "Secunde intre doua pozitii, pentru fiecare mod. Intre 1 si 600.",
                style = MaterialTheme.typography.bodySmall
            )
            GpsMode.entries.forEach { m ->
                IntervalField(m, intervals[m] ?: m.defaultIntervalMs) { ms -> viewModel.setInterval(m, ms) }
            }

            Section("Baterie")
            ThresholdField(threshold) { viewModel.setBatteryThreshold(it) }
            Text(
                "Sub $threshold%, cu telefonul neconectat, se trece pe Night. Se revine la modul ales " +
                    "peste ${threshold + BatteryPolicy.HYSTERESIS_PCT}% sau cand telefonul e pus la incarcat.",
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 4.dp)
            )

            Section("Acum")
            Text(
                "Baterie: " + (battery?.let { "$it%" } ?: "necunoscut") +
                    if (charging) " (la incarcat)" else ""
            )
            Text(
                if (isRunning) "Mod aplicat: ${effective?.label ?: "-"}" +
                    if (effective != null && effective != mode) " (din cauza bateriei)" else ""
                else "Monitorizarea este oprita"
            )

            Section("Senzori")
            Text(
                "Agregate pe secunda: amplitudinea si dispersia vibratiilor, socurile, rotatiile. " +
                    "Se colecteaza cat timp ruleaza monitorizarea, si in stationare. " +
                    "Aproximativ 12 MB pe zi; se exporta cate un fisier pe zi.",
                style = MaterialTheme.typography.bodySmall
            )
            SwitchRow("Accelerometru", accel) { viewModel.setSensorAccel(it) }
            SwitchRow("Giroscop", gyro) { viewModel.setSensorGyro(it) }

            OutlinedButton(
                onClick = { viewModel.selectTab(MainViewModel.Tab.SENZORI) },
                modifier = Modifier.padding(top = 8.dp)
            ) { Text("Senzori in timp real") }

            VehiclesSection(viewModel)
            RawRecordingSection(viewModel)
            GpxSection(viewModel)
            Spacer(Modifier.height(24.dp))
        }
    }
}

/**
 * Inregistrarea bruta: cateva minute de accelerometru si giroscop la frecventa
 * maxima, cu o eticheta, salvate intr-un fisier separat (vezi [RawRecorder]).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RawRecordingSection(viewModel: MainViewModel) {
    val state by viewModel.rawState.collectAsState()
    var label by rememberSaveable { mutableStateOf("") }
    var durationText by rememberSaveable { mutableStateOf(RawRecordingFormat.DURATIONS_S[1].toString()) }
    val duration = durationText.toIntOrNull()?.takeIf { it in 1..RawRecordingFormat.MAX_DURATION_S }

    // Fisierul nou apare in lista de pe ecranul Tahograf.
    LaunchedEffect(state) { if (state is RawRecorder.State.Done) viewModel.refreshExports() }

    val recording = state as? RawRecorder.State.Recording
    val idle = recording == null

    Section("Inregistrare bruta (frecventa maxima)")
    Text(
        "Citirile brute ale accelerometrului si giroscopului, cat de repede poate telefonul " +
            "(de obicei 200–500 pe secunda), pentru turatia motorului si alte vibratii rapide. " +
            "Merge si cu ecranul stins. Un minut are ~3 MB, o jumatate de ora ~100 MB; fisierul se " +
            "salveaza in Descarcari/TahoApp, cu eticheta si ora pornirii in nume.",
        style = MaterialTheme.typography.bodySmall
    )
    OutlinedTextField(
        value = label,
        onValueChange = { label = it.take(40) },
        label = { Text("Eticheta (ex.: 600, ralanti camion)") },
        singleLine = true,
        enabled = idle,
        modifier = Modifier.fillMaxWidth().padding(top = 6.dp)
    )
    Row(
        Modifier.horizontalScroll(rememberScrollState()).padding(top = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        RawRecordingFormat.PRESET_LABELS.forEach { p ->
            FilterChip(selected = label == p, onClick = { label = p }, enabled = idle, label = { Text(p) })
        }
    }
    OutlinedTextField(
        value = durationText,
        onValueChange = { v -> durationText = v.filter(Char::isDigit).take(4) },
        label = { Text("Durata (secunde, 1–${RawRecordingFormat.MAX_DURATION_S})") },
        isError = duration == null,
        singleLine = true,
        enabled = idle,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
    )
    Row(
        Modifier.horizontalScroll(rememberScrollState()).padding(top = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        RawRecordingFormat.DURATIONS_S.forEach { d ->
            FilterChip(
                selected = duration == d,
                onClick = { durationText = d.toString() },
                enabled = idle,
                label = { Text(durationLabel(d)) }
            )
        }
    }

    if (recording != null) {
        val elapsed = ((System.currentTimeMillis() - recording.startMs) / 1000).toInt()
            .coerceIn(0, recording.durationS)
        val secs = elapsed.coerceAtLeast(1)
        Text(
            "Inregistrez „${recording.label.ifBlank { "fara eticheta" }}”: " +
                "${clock(elapsed)} / ${clock(recording.durationS)}",
            modifier = Modifier.padding(top = 8.dp)
        )
        Text(
            "Accelerometru ~${recording.accSamples / secs}/s, giroscop ~${recording.gyroSamples / secs}/s",
            style = MaterialTheme.typography.bodySmall
        )
        LinearProgressIndicator(
            progress = { elapsed / recording.durationS.toFloat() },
            modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)
        )
        OutlinedButton(onClick = { viewModel.stopRawRecording() }) { Text("Opreste si salveaza") }
    } else {
        Button(
            onClick = { duration?.let { viewModel.startRawRecording(label, it) } },
            enabled = duration != null,
            modifier = Modifier.padding(top = 8.dp)
        ) { Text("Porneste inregistrarea" + (duration?.let { " (${durationLabel(it)})" } ?: "")) }
        when (val s = state) {
            is RawRecorder.State.Done -> Text(
                (if (s.savedToDownloads) "Salvat in Descarcari/TahoApp: " else "Salvat in aplicatie: ") +
                    "${s.fileName} — ${s.seconds} s, accelerometru ${s.accHz} Hz, giroscop ${s.gyroHz} Hz",
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 4.dp)
            )
            is RawRecorder.State.Failed -> Text(
                "Inregistrarea a esuat: ${s.reason}",
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 4.dp)
            )
            else -> Unit
        }
    }
}

/**
 * Motocicletele: numele apar ca butoane in notificarea „Pe motocicleta” si in
 * meniul Ziua. Matricula e optionala.
 */
@Composable
private fun VehiclesSection(viewModel: MainViewModel) {
    val motos by viewModel.motos.collectAsState()
    Section("Motociclete")
    Text(
        "Cand aplicatia recunoaste motocicleta (dupa giroscop), intreaba printr-o notificare cu cate " +
            "un buton pentru fiecare. Drumul cu motocicleta nu se pune pe tahograf.",
        style = MaterialTheme.typography.bodySmall
    )
    motos.forEachIndexed { i, (name, plate) ->
        var n by remember(i) { mutableStateOf(name) }
        var p by remember(i) { mutableStateOf(plate) }
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = n,
                onValueChange = { n = it.take(20); viewModel.setMoto(i, n, p) },
                label = { Text("Motocicleta ${i + 1}") },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            OutlinedTextField(
                value = p,
                onValueChange = { p = it.uppercase().take(12); viewModel.setMoto(i, n, p) },
                label = { Text("Matricula") },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

/** Fisiere GPX cu traseele zilnice, pentru gpx.studio, Google Earth, Komoot. */
@Composable
private fun GpxSection(viewModel: MainViewModel) {
    val interval by viewModel.gpxInterval.collectAsState()
    val exporting by viewModel.gpxExporting.collectAsState()
    var text by rememberSaveable { mutableStateOf(interval.toString()) }
    val value = text.toIntOrNull()?.takeIf { it in GpxFormat.MIN_INTERVAL_S..GpxFormat.MAX_INTERVAL_S }

    Section("Harta (GPX)")
    Text(
        "Cate un fisier GPX pe zi, cu traseul, in Descarcari/TahoApp. Se deschide pe gpx.studio " +
            "(trage fisierul in pagina), in Google Earth sau in Komoot. Pozitiile mai imprecise de " +
            "${GpxFormat.MAX_ACCURACY_M.toInt()} m nu intra; golurile de peste 3 minute rup traseul.",
        style = MaterialTheme.typography.bodySmall
    )
    OutlinedTextField(
        value = text,
        onValueChange = { v ->
            text = v.filter(Char::isDigit).take(4)
            text.toIntOrNull()?.takeIf { it in GpxFormat.MIN_INTERVAL_S..GpxFormat.MAX_INTERVAL_S }
                ?.let { viewModel.setGpxInterval(it) }
        },
        label = { Text("Un punct la fiecare (secunde)") },
        isError = value == null,
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = Modifier.fillMaxWidth().padding(top = 6.dp)
    )
    Text(
        "1 s pastreaza tot (fisiere mari); 5 s e destul pentru harta; 30–60 s pentru o privire de ansamblu.",
        style = MaterialTheme.typography.bodySmall
    )
    Button(
        onClick = { viewModel.exportGpx() },
        enabled = value != null && !exporting,
        modifier = Modifier.padding(top = 8.dp)
    ) { Text(if (exporting) "Se creeaza…" else "Creeaza fisiere GPX") }
}

/** „30 s”, „1 min”, „5 min”. */
private fun durationLabel(seconds: Int): String =
    if (seconds < 60) "$seconds s" else if (seconds % 60 == 0) "${seconds / 60} min" else clock(seconds)

/** „0:23”, „4:05”. */
private fun clock(seconds: Int): String = "%d:%02d".format(seconds / 60, seconds % 60)

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun Section(title: String) {
    HorizontalDivider(Modifier.padding(top = 16.dp, bottom = 8.dp))
    Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
}

/** „1 s (1 Hz)”, „5 s (0,2 Hz)”. */
private fun describe(ms: Long): String {
    val s = ms / 1000.0
    val hz = 1000.0 / ms
    return String.format(Locale.US, "%s s (%s Hz)", trim(s), trim(hz))
}

private fun trim(v: Double): String =
    if (v == Math.floor(v)) v.toLong().toString() else String.format(Locale.US, "%.2f", v).trimEnd('0')

@Composable
private fun IntervalField(mode: GpsMode, ms: Long, onChange: (Long) -> Unit) {
    var text by remember(mode) { mutableStateOf(trim(ms / 1000.0)) }
    val seconds = text.toDoubleOrNull()
    val valid = seconds != null && seconds >= 1.0 && seconds <= 600.0

    OutlinedTextField(
        value = text,
        onValueChange = { v ->
            text = v.filter { it.isDigit() || it == '.' }.take(6)
            text.toDoubleOrNull()?.takeIf { it in 1.0..600.0 }?.let { onChange((it * 1000).toLong()) }
        },
        label = { Text("${mode.label} (secunde)") },
        isError = !valid,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        singleLine = true,
        modifier = Modifier.fillMaxWidth().padding(top = 6.dp)
    )
}

@Composable
private fun ThresholdField(pct: Int, onChange: (Int) -> Unit) {
    var text by remember { mutableStateOf(pct.toString()) }
    val value = text.toIntOrNull()

    OutlinedTextField(
        value = text,
        onValueChange = { v ->
            text = v.filter(Char::isDigit).take(2)
            text.toIntOrNull()?.takeIf { it in 5..90 }?.let(onChange)
        },
        label = { Text("Prag baterie (%)") },
        isError = value == null || value !in 5..90,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        singleLine = true,
        modifier = Modifier.fillMaxWidth()
    )
}
