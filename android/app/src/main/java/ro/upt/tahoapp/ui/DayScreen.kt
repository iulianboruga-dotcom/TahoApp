package ro.upt.tahoapp.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.GpsOff
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LocalShipping
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.TwoWheeler
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import ro.upt.tahoapp.domain.context.DayTimeline
import ro.upt.tahoapp.domain.context.PlaceKinds
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val HOUR = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT)
private val DAY_NAMES = listOf("Lu", "Ma", "Mi", "Jo", "Vi", "Sa", "Du")
private val LONG_DATE = DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy", Locale("ro"))
private val SHORT_DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy", Locale.ROOT)

/**
 * Istoricul: ce ai facut intr-o zi — cu ce te-ai deplasat, de unde pana unde,
 * unde ai stat — si cat ai stat la lucru. Zilele saptamanii se aleg de sus;
 * sagetile schimba saptamana. „Simplu” arata doar orele de lucru pe fiecare zi.
 *
 * Cu [confirmMode] (deschis din Setari → „Confirma vehiculele”) apar doar
 * cursele, fiecare cu vehiculul dedus, scorul si butoanele de confirmare.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DayScreen(viewModel: MainViewModel, confirmMode: Boolean = false) {
    val selected by viewModel.selectedDay.collectAsState()
    val day by viewModel.day.collectAsState()
    val loading by viewModel.dayLoading.collectAsState()
    val simple by viewModel.simpleView.collectAsState()
    val simpleShown = simple && !confirmMode

    var pickTrip by remember { mutableStateOf<DayTimeline.Trip?>(null) }
    var openStay by remember { mutableStateOf<DayTimeline.Stay?>(null) }

    BackHandler {
        viewModel.selectTab(if (confirmMode) MainViewModel.Tab.SETARI else MainViewModel.Tab.TAHOGRAF)
    }
    LaunchedEffect(simpleShown) { if (simpleShown) viewModel.loadWeek() else viewModel.loadDay() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (confirmMode) "Confirma vehiculele" else "Istoric") },
                actions = {
                    if (!confirmMode) {
                        TextButton(onClick = { viewModel.setSimpleView(!simple) }) { Text(if (simple) "Detaliat" else "Simplu") }
                    }
                    TextButton(onClick = { if (simpleShown) viewModel.loadWeek(force = true) else viewModel.loadDay(force = true) }) {
                        Text("Reincarca")
                    }
                }
            )
        }
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            WeekRow(selected) { viewModel.selectDay(it) }
            if (simpleShown) {
                WeekSimple(viewModel)
                return@Column
            }
            if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            val d = day
            if (d == null || d.date != selected) {
                if (!loading) Text("Nimic incarcat.", modifier = Modifier.padding(16.dp))
                return@Column
            }
            LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
                if (confirmMode) {
                    item { DateTitle(d.date) }
                    val trips = d.segments.filterIsInstance<DayTimeline.Trip>()
                    if (trips.isEmpty()) item { Text("Nicio cursa in ziua asta.", modifier = Modifier.padding(vertical = 16.dp)) }
                    items(trips) { t -> ConfirmRow(t, viewModel) }
                } else {
                    item { Summary(d) }
                    if (d.segments.isEmpty()) {
                        item { Text("Nicio pozitie salvata in ziua asta.", modifier = Modifier.padding(vertical = 16.dp)) }
                    }
                    val last = d.segments.lastIndex
                    items(d.segments.size) { i ->
                        val s = d.segments[i]
                        SegmentRow(
                            s,
                            shownStart = if (i == 0) d.restFrom else null,
                            shownEnd = if (i == last) d.restUntil else null,
                            ongoing = i == last && d.isToday && s is DayTimeline.Stay,
                            onClick = {
                                when (s) {
                                    is DayTimeline.Trip -> pickTrip = s
                                    is DayTimeline.Stay -> openStay = s
                                    else -> Unit
                                }
                            }
                        )
                    }
                }
                item { Spacer(Modifier.padding(12.dp)) }
            }
        }
    }

    pickTrip?.let { t -> VehicleDialog(t, viewModel) { pickTrip = null } }
    openStay?.let { s -> StayDialog(s, viewModel) { openStay = null } }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WeekRow(selected: LocalDate, onSelect: (LocalDate) -> Unit) {
    val monday = selected.with(DayOfWeek.MONDAY)
    val today = LocalDate.now()
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        TextButton(onClick = { onSelect(selected.minusWeeks(1)) }) { Text("‹") }
        for (i in 0..6) {
            val d = monday.plusDays(i.toLong())
            FilterChip(
                selected = d == selected,
                enabled = !d.isAfter(today),
                onClick = { onSelect(d) },
                label = { Text("${DAY_NAMES[i]} ${d.dayOfMonth}") }
            )
        }
        TextButton(onClick = { onSelect(selected.plusWeeks(1).let { if (it.isAfter(today)) today else it }) }) { Text("›") }
    }
}

@Composable
private fun DateTitle(date: LocalDate) {
    Text(
        date.format(LONG_DATE).replaceFirstChar { it.titlecase(Locale("ro")) },
        style = MaterialTheme.typography.titleMedium,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
    )
}

@Composable
private fun Summary(d: MainViewModel.DayView) {
    Card(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Column(Modifier.padding(12.dp).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            DateTitle(d.date)
            Text("La lucru", style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(top = 4.dp))
            Text(
                d.workMs?.let { hm(it) } ?: "—",
                style = MaterialTheme.typography.headlineMedium,
                fontFamily = FontFamily.Monospace
            )
            d.work?.let { (a, b) ->
                Text("${clock(a)} – ${clock(b)}" + if (d.isToday && b >= System.currentTimeMillis() - 60_000) " (acum)" else "",
                    style = MaterialTheme.typography.bodySmall)
            }
            Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                Total("Condus", if (d.drivingMs > 0) hm(d.drivingMs) else "—")
                Total("Km camion", String.format(Locale.US, "%.0f", d.truckKm))
                Total("Moto", if (d.motoMs > 0) hm(d.motoMs) else "—")
                Total("Km moto", if (d.motoKm > 0) String.format(Locale.US, "%.1f", d.motoKm) else "—")
            }
            // Munca, disponibilitatea si pauza nu se arata: fara tahograf nu se pot
            // deosebi, iar pauza „pana la miezul noptii” nu spune nimic. La conectarea
            // la tahograf (vezi docs/10 §12) se pot readuce din jurnal:
            // Total("Munca", d.totals[DriverStatus.WORK])
            // Total("Disponibil", d.totals[DriverStatus.AVAILABILITY])
            // Total("Pauza", d.totals[DriverStatus.REST])
        }
    }
}

@Composable
private fun Total(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, style = MaterialTheme.typography.labelSmall)
        Text(value, fontFamily = FontFamily.Monospace)
    }
}

/** Varianta simplificata: cat ai stat la lucru in fiecare zi a saptamanii, si totalul. */
@Composable
private fun WeekSimple(viewModel: MainViewModel) {
    val week by viewModel.weekWork.collectAsState()
    val loading by viewModel.weekLoading.collectAsState()
    val selected by viewModel.selectedDay.collectAsState()
    val monday = selected.with(DayOfWeek.MONDAY)
    if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        item {
            Text(
                "Saptamana ${monday.format(SHORT_DATE)} – ${monday.plusDays(6).format(SHORT_DATE)}",
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)
            )
        }
        items(7) { i ->
            val date = monday.plusDays(i.toLong())
            val v = week[date]
            Row(
                Modifier.fillMaxWidth().clickable {
                    viewModel.setSimpleView(false); viewModel.selectDay(date)
                }.padding(vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("${DAY_NAMES[i]} ${date.format(SHORT_DATE)}", modifier = Modifier.weight(1f))
                Text(
                    v?.work?.let { (a, b) -> "${clock(a)}–${clock(b)}" } ?: "",
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier.padding(end = 12.dp)
                )
                Text(
                    v?.workMs?.let { hm(it) } ?: if (v == null && date.isAfter(LocalDate.now())) "" else if (v == null) "…" else "—",
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.width(72.dp),
                    textAlign = TextAlign.End
                )
            }
            HorizontalDivider()
        }
        item {
            val total = week.values.sumOf { it.workMs ?: 0L }
            Row(Modifier.fillMaxWidth().padding(vertical = 12.dp)) {
                Text("Total", fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                Text(hm(total), fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
            }
            Text(
                "De la sosirea la camion pana la plecarea spre casa. Atinge o zi pentru detalii.",
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
}

@Composable
private fun SegmentRow(
    s: DayTimeline.Segment,
    shownStart: Long?,
    shownEnd: Long?,
    ongoing: Boolean,
    onClick: () -> Unit
) {
    val start = shownStart ?: s.start
    val end = shownEnd ?: s.end
    val time = clock(start) + "–" + if (ongoing) "acum" else clock(end)
    val (icon, title, detail) = when (s) {
        is DayTimeline.Trip -> Triple(
            vehicleIcon(s.vehicle),
            tripTitle(s),
            listOfNotNull(
                "${s.from?.name ?: "?"} → ${s.to?.name ?: "?"}",
                String.format(Locale.US, "%.1f km", s.distanceKm),
                if (s.maxSpeedKmh > 0) String.format(Locale.US, "max %.0f km/h", s.maxSpeedKmh) else null,
                hm(s.end - s.start)
            ).joinToString(" · ")
        )
        is DayTimeline.Stay -> Triple(
            if (s.place?.kind == PlaceKinds.HOME) Icons.Filled.Home else Icons.Filled.Place,
            s.place?.name ?: String.format(Locale.US, "Loc nesalvat (%.4f, %.4f)", s.lat, s.lon),
            listOfNotNull(
                hm(end - start),
                if (shownStart != null && shownStart < s.start) "de ieri ${clock(shownStart)}" else null,
                if (shownEnd != null && shownEnd > s.end) "pana maine ${clock(shownEnd)}" else null
            ).joinToString(" · ")
            // Activitatea din jurnal (munca/disponibil/pauza) nu se mai arata; vezi Summary.
        )
        is DayTimeline.NoSignal -> Triple(Icons.Filled.GpsOff, "Fara semnal GPS", hm(s.end - s.start))
    }
    Row(
        Modifier.fillMaxWidth().clickable(enabled = s !is DayTimeline.NoSignal, onClick = onClick).padding(vertical = 6.dp),
        verticalAlignment = Alignment.Top
    ) {
        Text(time, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall, modifier = Modifier.width(92.dp))
        Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp))
        Column(Modifier.padding(start = 8.dp)) {
            Text(title, fontWeight = FontWeight.SemiBold)
            Text(detail, style = MaterialTheme.typography.bodySmall)
        }
    }
    HorizontalDivider()
}

/** O cursa, in modul de confirmare: vehiculul dedus, scorul si butoanele vehiculelor. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ConfirmRow(t: DayTimeline.Trip, viewModel: MainViewModel) {
    val vehicles by viewModel.vehicles.collectAsState()
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(vehicleIcon(t.vehicle), contentDescription = null, modifier = Modifier.size(20.dp))
            Text(
                "${clock(t.start)}–${clock(t.end)}  ${tripTitle(t)}",
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(start = 8.dp)
            )
        }
        Text(
            "${t.from?.name ?: "?"} → ${t.to?.name ?: "?"} · " + String.format(Locale.US, "%.1f km · max %.0f km/h", t.distanceKm, t.maxSpeedKmh) +
                " · " + scoreText(t),
            style = MaterialTheme.typography.bodySmall
        )
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            vehicles.forEach { v ->
                FilterChip(
                    selected = t.confirmed && t.vehicle == v.kind && (t.label ?: "") == v.short,
                    onClick = { viewModel.confirmTrip(t, v.key) },
                    label = { Text(v.display) }
                )
            }
        }
    }
    HorizontalDivider()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun VehicleDialog(t: DayTimeline.Trip, viewModel: MainViewModel, onClose: () -> Unit) {
    val vehicles by viewModel.vehicles.collectAsState()
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Cu ce ai mers?") },
        text = {
            Column {
                Text(
                    "${clock(t.start)}–${clock(t.end)} · ${t.from?.name ?: "?"} → ${t.to?.name ?: "?"} · " +
                        String.format(Locale.US, "%.1f km", t.distanceKm),
                    style = MaterialTheme.typography.bodySmall
                )
                Text("Acum: ${tripTitle(t)} · ${scoreText(t)}", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp))
                vehicles.forEach { v ->
                    TextButton(onClick = { viewModel.confirmTrip(t, v.key); onClose() }) {
                        Icon(vehicleIcon(v.kind), contentDescription = null, modifier = Modifier.size(18.dp))
                        Text("  ${v.title}: ${v.display}")
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("Inchide") } }
    )
}

/** O oprire: coordonatele (copiere, Google Maps) si salvarea ca loc, cu nume. */
@Composable
private fun StayDialog(s: DayTimeline.Stay, viewModel: MainViewModel, onClose: () -> Unit) {
    PlaceDialog(
        title = if (s.place == null) "Salveaza locul" else s.place.name,
        subtitle = coords(s.lat, s.lon) + " · ${clock(s.start)}–${clock(s.end)}",
        warning = if (s.place != null) "Locul e deja salvat; salvarea face un loc nou." else null,
        initialName = "",
        initialKind = PlaceKinds.OTHER,
        onSave = { name, kind -> viewModel.saveStayAsPlace(name, kind, s); onClose() },
        onCancel = onClose,
        lat = s.lat,
        lon = s.lon
    )
}

private fun vehicleIcon(k: DayTimeline.VehicleKind) = when (k) {
    DayTimeline.VehicleKind.MOTO -> Icons.Filled.TwoWheeler
    DayTimeline.VehicleKind.CAR -> Icons.Filled.DirectionsCar
    else -> Icons.Filled.LocalShipping
}

private fun scoreText(t: DayTimeline.Trip): String =
    if (t.confirmed) "confirmat" else if (t.vehicle == DayTimeline.VehicleKind.UNKNOWN) "fara giroscop" else "dedus ${t.score}%"

/** Simbolul arata deja vehiculul; titlul e matricula (sau numele), altfel felul vehiculului. */
private fun tripTitle(t: DayTimeline.Trip): String {
    val kind = when (t.vehicle) {
        DayTimeline.VehicleKind.MOTO -> "Moto"
        DayTimeline.VehicleKind.TRUCK -> "Camion"
        DayTimeline.VehicleKind.CAR -> "Masina"
        DayTimeline.VehicleKind.UNKNOWN -> "Deplasare"
    }
    val odo = if (t.vehicle == DayTimeline.VehicleKind.TRUCK)
        t.odometerKm?.let { String.format(Locale.US, " · %,d km", it).replace(',', '.') } ?: "" else ""
    val unsure = if (!t.confirmed && t.vehicle != DayTimeline.VehicleKind.UNKNOWN) " ?" else ""
    return (t.label ?: kind) + odo + unsure
}

private fun clock(ms: Long): String = HOUR.format(Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()))

private fun hm(ms: Long): String {
    val m = ms / 60_000
    return if (m < 60) "$m min" else "%dh%02d".format(m / 60, m % 60)
}
