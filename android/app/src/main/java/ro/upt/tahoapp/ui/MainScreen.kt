package ro.upt.tahoapp.ui

import ro.upt.tahoapp.MainActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ro.upt.tahoapp.domain.model.Activity
import ro.upt.tahoapp.domain.model.ComplianceState
import ro.upt.tahoapp.domain.model.DriverStatus
import ro.upt.tahoapp.domain.model.LimitKind
import ro.upt.tahoapp.domain.gps.GpsMode
import ro.upt.tahoapp.domain.projection.Gap
import ro.upt.tahoapp.domain.rules.RegulationLimits
import java.io.File
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val TIME_FORMAT = DateTimeFormatter.ofPattern("dd.MM  HH:mm:ss").withZone(ZoneId.systemDefault())

private val DRIVING_COLOR = Color(0xFF2E7D32)
private val WORK_COLOR = Color(0xFFEF6C00)
private val AVAILABILITY_COLOR = Color(0xFF6A1B9A)
private val REST_COLOR = Color(0xFF1565C0)
private val ALERT_COLOR = Color(0xFFC62828)

private fun DriverStatus.color(): Color = when (this) {
    DriverStatus.DRIVING -> DRIVING_COLOR
    DriverStatus.WORK -> WORK_COLOR
    DriverStatus.AVAILABILITY -> AVAILABILITY_COLOR
    DriverStatus.REST -> REST_COLOR
}

private fun Duration.hhmm(): String {
    val minutes = coerceAtLeast(Duration.ZERO).toMinutes()
    return "%d:%02d".format(minutes / 60, minutes % 60)
}

private fun Duration.hhmmss(): String {
    val seconds = coerceAtLeast(Duration.ZERO).seconds
    return "%02d:%02d:%02d".format(seconds / 3600, (seconds / 60) % 60, seconds % 60)
}

/**
 * Ecranul aplicatiei: trei meniuri, in bara de jos — Tahograf, Locuri, Setari.
 * Mesajele scurte (snackbar) se afiseaza aici, ca sa apara din oricare meniu.
 */
@Composable
fun MainScreen(
    viewModel: MainViewModel,
    onRequestPermissions: () -> Unit
) {
    val tab by viewModel.tab.collectAsState()
    val message by viewModel.message.collectAsState()
    val snackbar = remember { SnackbarHostState() }

    // Notificarea „ai ajuns la camion” a fost atinsa.
    val truckPrompt by MainActivity.truckPrompt.collectAsState()
    LaunchedEffect(truckPrompt) {
        if (truckPrompt) {
            MainActivity.truckPrompt.value = false
            viewModel.openTruckPrompt()
        }
    }

    LaunchedEffect(message) {
        message?.let {
            snackbar.showSnackbar(it)
            viewModel.consumeMessage()
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = tab == MainViewModel.Tab.TAHOGRAF,
                    onClick = { viewModel.selectTab(MainViewModel.Tab.TAHOGRAF) },
                    icon = { Icon(Icons.Filled.Speed, contentDescription = null) },
                    label = { Text("Tahograf") }
                )
                NavigationBarItem(
                    selected = tab == MainViewModel.Tab.ISTORIC,
                    onClick = { viewModel.selectTab(MainViewModel.Tab.ISTORIC) },
                    icon = { Icon(Icons.Filled.History, contentDescription = null) },
                    label = { Text("Istoric") }
                )
                NavigationBarItem(
                    selected = tab == MainViewModel.Tab.LOCURI,
                    onClick = { viewModel.selectTab(MainViewModel.Tab.LOCURI) },
                    icon = { Icon(Icons.Filled.Place, contentDescription = null) },
                    label = { Text("Locuri") }
                )
                NavigationBarItem(
                    selected = tab == MainViewModel.Tab.SPRINT,
                    onClick = { viewModel.selectTab(MainViewModel.Tab.SPRINT) },
                    icon = { Icon(Icons.Filled.Timer, contentDescription = null) },
                    label = { Text("Sprint") }
                )
                NavigationBarItem(
                    selected = tab == MainViewModel.Tab.SETARI || tab == MainViewModel.Tab.SENZORI || tab == MainViewModel.Tab.VEHICULE,
                    onClick = { viewModel.selectTab(MainViewModel.Tab.SETARI) },
                    icon = { Icon(Icons.Filled.Settings, contentDescription = null) },
                    label = { Text("Setari") }
                )
            }
        }
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when (tab) {
                MainViewModel.Tab.TAHOGRAF -> TachographScreen(viewModel, onRequestPermissions)
                MainViewModel.Tab.LOCURI -> PlacesScreen(viewModel)
                MainViewModel.Tab.ISTORIC -> DayScreen(viewModel)
                MainViewModel.Tab.VEHICULE -> DayScreen(viewModel, confirmMode = true)
                MainViewModel.Tab.SPRINT -> SprintScreen(viewModel)
                MainViewModel.Tab.SENZORI -> LiveSensorsScreen(viewModel)
                MainViewModel.Tab.SETARI -> SettingsScreen(viewModel)
            }
        }
    }
}

/** Meniul Tahograf: starea, limitele, comenzile, istoricul. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TachographScreen(
    viewModel: MainViewModel,
    onRequestPermissions: () -> Unit
) {
    val compliance by viewModel.compliance.collectAsState()
    val activities by viewModel.activities.collectAsState()
    val isRunning by viewModel.isRunning.collectAsState()
    val exportFiles by viewModel.exportFiles.collectAsState()
    val exporting by viewModel.exporting.collectAsState()
    val eventCount by viewModel.eventCount.collectAsState()
    val pointCount by viewModel.pointCount.collectAsState()
    val notificationsEnabled by viewModel.notificationsEnabled.collectAsState()
    val dialog by viewModel.dialog.collectAsState()
    val gpsMode by viewModel.gpsMode.collectAsState()
    val effectiveMode by viewModel.effectiveMode.collectAsState()
    val batteryLevel by viewModel.batteryLevel.collectAsState()
    val pendingGaps by viewModel.pendingGaps.collectAsState()
    val entryGap by viewModel.entryGap.collectAsState()

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris -> viewModel.importJournal(uris) }

    LaunchedEffect(Unit) { viewModel.refreshPermissions() }

    Scaffold(
        topBar = { TopAppBar(title = { Text("TahoApp") }) }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp)
        ) {
            if (!notificationsEnabled) {
                item { NotificationsDisabledBanner() }
            }

            if (pendingGaps.isNotEmpty()) {
                item { PendingGapsCard(pendingGaps) { viewModel.openGapEntry(it) } }
            }

            item { StatusCard(compliance, isRunning) }

            item { Spacer(Modifier.height(12.dp)) }

            item { StatusSelector(compliance?.currentStatus) { viewModel.setStatus(it) } }

            item { Spacer(Modifier.height(16.dp)) }

            compliance?.let { state ->
                item { LimitsPanel(state) }
                if (state.hasRestDebt) {
                    item { RestDebtCard(state) }
                }
                if (state.hasViolations) {
                    item { ViolationsCard(state) }
                }
            }

            item { Spacer(Modifier.height(16.dp)) }

            item {
                Controls(
                    isRunning = isRunning,
                    onToggle = {
                        if (isRunning) viewModel.requestStop() else {
                            onRequestPermissions()
                            viewModel.requestStart()
                        }
                    },
                    exporting = exporting,
                    onExport = { viewModel.exportAll() }
                )
            }

            item {
                TextButton(onClick = { importLauncher.launch(arrayOf("text/*", "application/octet-stream")) }) {
                    Text("Importa jurnal din fisier (copie de siguranta)")
                }
            }

            item {
                GpsModeRow(
                    chosen = gpsMode,
                    effective = if (isRunning) effectiveMode else null,
                    battery = batteryLevel,
                    onSelect = { viewModel.setGpsMode(it) }
                )
            }

            item {
                Text(
                    "$eventCount evenimente  |  $pointCount pozitii  |  ${activities.size} perioade",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(vertical = 6.dp)
                )
                HorizontalDivider()
            }

            item {
                Text(
                    "Istoric",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(vertical = 8.dp)
                )
            }

            if (activities.isEmpty()) {
                item {
                    Text(
                        "Nicio inregistrare. Apasa Porneste si condu cateva minute.",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(vertical = 16.dp)
                    )
                }
            }

            items(activities.sortedByDescending { it.start }) { activity ->
                ActivityRow(activity, compliance?.evaluatedAt ?: Instant.now())
            }

            if (exportFiles.isNotEmpty()) {
                item { ExportSection(exportFiles, viewModel) }
            }
        }
    }

    when (dialog) {
        MainViewModel.Dialog.History -> HistoryDialog(
            onDeclare = { current, previous -> viewModel.declareHistory(current, previous) },
            onSkip = { viewModel.skipHistory() }
        )

        MainViewModel.Dialog.ShiftStart -> ShiftStartDialog(
            initialPlate = viewModel.lastPlate,
            initialOdometer = viewModel.lastOdometer,
            onStart = { plate, km -> viewModel.startShift(plate, km) },
            onCancel = { viewModel.dismissDialog() }
        )

        MainViewModel.Dialog.TruckArrival -> ShiftStartDialog(
            initialPlate = viewModel.lastPlate,
            initialOdometer = viewModel.lastOdometer,
            onStart = { plate, km -> viewModel.recordTruck(plate, km) },
            onCancel = { viewModel.dismissDialog() },
            title = "Ai ajuns la camion",
            confirmLabel = "Salveaza"
        )

        MainViewModel.Dialog.ManualEntry -> entryGap?.let { gap ->
            ManualEntryDialog(
                gap = gap,
                beforeStart = viewModel.entryBeforeStart,
                onConfirm = { viewModel.fillGap(it) },
                onCancel = { viewModel.cancelGapEntry() }
            )
        }

        MainViewModel.Dialog.ShiftEnd -> ShiftEndDialog(
            initialOdometer = viewModel.lastOdometer,
            onEnd = { km -> viewModel.endShift(km) },
            onCancel = { viewModel.dismissDialog() }
        )

        null -> Unit
    }
}

/** Intervalele fara date care asteapta introducerea manuala. */
@Composable
private fun PendingGapsCard(gaps: List<Gap>, onFill: (Gap) -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp),
        colors = CardDefaults.cardColors(containerColor = WORK_COLOR.copy(alpha = 0.12f))
    ) {
        Column(Modifier.padding(12.dp)) {
            Text(
                if (gaps.size == 1) "Un interval fara date" else "${gaps.size} intervale fara date",
                fontWeight = FontWeight.SemiBold,
                color = WORK_COLOR
            )
            Text(
                "Pana nu le completezi, nu conteaza nici ca repaus, nici ca munca. " +
                    "Contoarele pot fi gresite.",
                style = MaterialTheme.typography.bodySmall
            )
            gaps.sortedByDescending { it.start }.take(5).forEach { gap ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        GAP_FORMAT.format(gap.start) + "  ->  " + GAP_FORMAT.format(gap.end) +
                            if (gap.automatic) "  (intrerupere)" else "",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = { onFill(gap) }) { Text("Completeaza") }
                }
            }
        }
    }
}

private val GAP_FORMAT = DateTimeFormatter.ofPattern("dd.MM HH:mm").withZone(ZoneId.systemDefault())

/** Alegerea rapida a modului GPS. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GpsModeRow(
    chosen: GpsMode,
    effective: GpsMode?,
    battery: Int?,
    onSelect: (GpsMode) -> Unit
) {
    Column(Modifier.padding(top = 10.dp)) {
        Text("Mod GPS", style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            GpsMode.entries.forEach { m ->
                FilterChip(
                    selected = chosen == m,
                    onClick = { onSelect(m) },
                    label = { Text(m.label) }
                )
            }
        }
        if (effective != null && effective != chosen) {
            Text(
                "Aplicat acum: ${effective.label} — baterie ${battery ?: "?"}%, telefonul nu e la incarcat.",
                style = MaterialTheme.typography.bodySmall,
                color = WORK_COLOR
            )
        }
    }
}

@Composable
private fun NotificationsDisabledBanner() {
    Card(
        modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp),
        colors = CardDefaults.cardColors(containerColor = ALERT_COLOR.copy(alpha = 0.12f))
    ) {
        Column(Modifier.padding(12.dp)) {
            Text(
                "Notificarile sunt dezactivate",
                fontWeight = FontWeight.SemiBold,
                color = ALERT_COLOR
            )
            Text(
                "Nu vei primi avertizarile inainte de pauza obligatorie. " +
                    "Activeaza-le din setarile telefonului. Pana atunci, urmareste barele de mai jos.",
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
}

/* ----------------------------------------------------------------- starea */

@Composable
private fun StatusCard(state: ComplianceState?, isRunning: Boolean) {
    val status = state?.currentStatus ?: DriverStatus.REST
    val color = if (isRunning) status.color() else Color.Gray

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = color)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = if (isRunning) status.label().uppercase() else "OPRIT",
                color = Color.White,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold
            )

            val elapsed = state?.let { Duration.between(it.currentStatusSince, it.evaluatedAt) }
            Text(
                text = if (isRunning && elapsed != null) elapsed.hhmmss() else "--:--:--",
                color = Color.White,
                fontSize = 42.sp,
                fontFamily = FontFamily.Monospace
            )

            if (isRunning && state != null) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "Mai poti conduce ${state.remainingEffective.hhmm()} — ${state.bindingLimit.explain()}",
                    color = Color.White.copy(alpha = 0.9f),
                    fontSize = 13.sp
                )
            }
        }
    }
}

private fun LimitKind.explain(): String = when (this) {
    LimitKind.CONTINUOUS -> "pana la pauza obligatorie"
    LimitKind.DAILY -> "limita zilnica"
    LimitKind.WEEKLY -> "limita saptamanala"
    LimitKind.BIWEEKLY -> "limita pe doua saptamani"
}

@Composable
private fun StatusSelector(current: DriverStatus?, onSelect: (DriverStatus) -> Unit) {
    Column {
        Text(
            "Starea curenta",
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(bottom = 6.dp)
        )
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            DriverStatus.entries.forEach { status ->
                val selected = status == current
                Button(
                    onClick = { onSelect(status) },
                    modifier = Modifier.weight(1f),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(4.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (selected) status.color() else Color.LightGray.copy(alpha = 0.4f),
                        contentColor = if (selected) Color.White else Color.DarkGray
                    )
                ) {
                    Text(status.shortLabel(), fontSize = 11.sp)
                }
            }
        }
    }
}

private fun DriverStatus.shortLabel(): String = when (this) {
    DriverStatus.DRIVING -> "Condus"
    DriverStatus.WORK -> "Munca"
    DriverStatus.AVAILABILITY -> "Disp."
    DriverStatus.REST -> "Repaus"
}

/* ---------------------------------------------------------------- limite */

@Composable
private fun LimitsPanel(state: ComplianceState) {
    Column {
        LimitBar(
            "Condus continuu",
            state.continuousDriving,
            RegulationLimits.CONTINUOUS_DRIVING_MAX,
            state.remainingContinuous
        )
        LimitBar("Astazi", state.dailyDriving, state.dailyLimit, state.remainingDaily)
        LimitBar(
            "Saptamana aceasta",
            state.weeklyDriving,
            RegulationLimits.WEEKLY_DRIVING_MAX,
            state.remainingWeekly
        )
        LimitBar(
            "Doua saptamani",
            state.biweeklyDriving,
            RegulationLimits.BIWEEKLY_DRIVING_MAX,
            state.remainingBiweekly
        )

        if (state.dailyFiguresImplausible) {
            Text(
                "Perioada de conducere curenta dureaza de peste 24 de ore. Probabil a lipsit " +
                    "un repaus zilnic sau inregistrarea a fost intrerupta — cifrele zilnice " +
                    "nu sunt de incredere.",
                style = MaterialTheme.typography.bodySmall,
                color = ALERT_COLOR,
                modifier = Modifier.padding(top = 6.dp)
            )
        }

        if (state.weeklyFiguresApproximate) {
            Text(
                "Limitele saptamanale sunt orientative: orele dinaintea instalarii nu au fost declarate.",
                style = MaterialTheme.typography.bodySmall,
                color = WORK_COLOR,
                modifier = Modifier.padding(top = 6.dp)
            )
        }
    }
}

@Composable
private fun LimitBar(
    label: String,
    used: Duration,
    limit: Duration,
    remaining: Duration
) {
    val fraction = if (limit.isZero) 0f
    else (used.seconds.toFloat() / limit.seconds.toFloat()).coerceIn(0f, 1f)

    val barColor = when {
        remaining.isZero -> ALERT_COLOR
        fraction > 0.9f -> WORK_COLOR
        else -> DRIVING_COLOR
    }

    Column(modifier = Modifier.padding(vertical = 5.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(label, style = MaterialTheme.typography.bodyMedium)
            Text(
                "${used.hhmm()} / ${limit.hhmm()}",
                style = MaterialTheme.typography.bodyMedium,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.SemiBold
            )
        }
        LinearProgressIndicator(
            progress = { fraction },
            modifier = Modifier.fillMaxWidth().height(6.dp).padding(top = 3.dp),
            color = barColor,
            trackColor = Color.LightGray.copy(alpha = 0.35f)
        )
    }
}

@Composable
private fun RestDebtCard(state: ComplianceState) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
        colors = CardDefaults.cardColors(containerColor = WORK_COLOR.copy(alpha = 0.12f))
    ) {
        Column(Modifier.padding(12.dp)) {
            Text("Repaus de compensat", fontWeight = FontWeight.SemiBold)
            Text(
                "Datorie: ${state.restCompensationOwed.hhmm()} — necesita un repaus " +
                    "neintrerupt de ${state.restCompensationBlock.hhmm()}",
                style = MaterialTheme.typography.bodySmall
            )
            state.restCompensationDeadline?.let {
                Text(
                    "Termen: ${TIME_FORMAT.format(it)}",
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
    }
}

@Composable
private fun ViolationsCard(state: ComplianceState) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
        colors = CardDefaults.cardColors(containerColor = ALERT_COLOR.copy(alpha = 0.10f))
    ) {
        Column(Modifier.padding(12.dp)) {
            Text(
                "${state.violations.size} incalcari inregistrate",
                fontWeight = FontWeight.SemiBold,
                color = ALERT_COLOR
            )
            state.violations.takeLast(3).forEach { violation ->
                Text(
                    "${violation.type.name} — depasire cu ${violation.exceededBy.hhmm()} " +
                        "la ${TIME_FORMAT.format(violation.occurredAt)}",
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
    }
}

/* -------------------------------------------------------------- comenzi */

@Composable
private fun Controls(
    isRunning: Boolean,
    onToggle: () -> Unit,
    exporting: Boolean,
    onExport: () -> Unit
) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = onToggle, modifier = Modifier.weight(1f)) {
            Text(if (isRunning) "Opreste" else "Porneste")
        }
        // Un singur export: jurnalul (copia de siguranta) si activitatile pe
        // saptamani, pozitiile pe zile.
        Button(onClick = onExport, enabled = !exporting, modifier = Modifier.weight(1f)) {
            Text(if (exporting) "Se salveaza..." else "Exporta CSV")
        }
    }
}

/* -------------------------------------------------------------- istoric */

@Composable
private fun ActivityRow(activity: Activity, now: Instant) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .width(4.dp)
                .height(38.dp)
                .background(activity.status.color(), RoundedCornerShape(2.dp))
        )
        Column(Modifier.weight(1f).padding(start = 10.dp)) {
            Text(activity.status.label(), fontWeight = FontWeight.SemiBold)
            Text(
                TIME_FORMAT.format(activity.start) + "  ->  " +
                    (activity.end?.let { TIME_FORMAT.format(it) } ?: "in curs"),
                style = MaterialTheme.typography.bodySmall
            )
        }
        Text(
            activity.duration(now).hhmmss(),
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold
        )
    }
    HorizontalDivider(color = Color.LightGray.copy(alpha = 0.4f))
}

@Composable
private fun ExportSection(files: List<File>, viewModel: MainViewModel) {
    Column(Modifier.padding(top = 20.dp)) {
        Text("Fisiere generate", style = MaterialTheme.typography.titleMedium)
        Text(
            "Salvate si in Descarcari/TahoApp. Cele mai recente ${minOf(files.size, MAX_LISTED_FILES)} din ${files.size}.",
            style = MaterialTheme.typography.bodySmall
        )
        files.take(MAX_LISTED_FILES).forEach { file ->
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    file.name,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.bodySmall
                )
                TextButton(onClick = { viewModel.open(file) }) { Text("Deschide") }
                TextButton(onClick = { viewModel.share(file) }) { Text("Trimite") }
            }
        }
    }
}

/** Cate fisiere se afiseaza; restul raman in Descarcari/TahoApp. */
private const val MAX_LISTED_FILES = 12
