package ro.upt.tahoapp.ui

import androidx.activity.compose.BackHandler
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
import androidx.compose.material.icons.filled.GpsOff
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LocalShipping
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.TwoWheeler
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import ro.upt.tahoapp.domain.context.DayTimeline
import ro.upt.tahoapp.domain.context.PlaceKinds
import ro.upt.tahoapp.domain.model.DriverStatus
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val HOUR = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT)
private val DAY_NAMES = listOf("Lu", "Ma", "Mi", "Jo", "Vi", "Sa", "Du")

/**
 * Ce ai facut intr-o zi: cu ce te-ai deplasat, de unde pana unde, unde ai stat
 * si ce activitate ai avut acolo — din pozitii, giroscop, locurile salvate si
 * jurnal. Zilele saptamanii se aleg de sus; sagetile schimba saptamana.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DayScreen(viewModel: MainViewModel) {
    val selected by viewModel.selectedDay.collectAsState()
    val day by viewModel.day.collectAsState()
    val loading by viewModel.dayLoading.collectAsState()

    BackHandler { viewModel.selectTab(MainViewModel.Tab.TAHOGRAF) }
    LaunchedEffect(Unit) { viewModel.loadDay() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Ziua") },
                actions = { TextButton(onClick = { viewModel.loadDay() }) { Text("Reincarca") } }
            )
        }
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            WeekRow(selected) { viewModel.selectDay(it) }
            if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            val d = day
            if (d == null || d.date != selected) {
                if (!loading) Text("Nimic incarcat.", modifier = Modifier.padding(16.dp))
                return@Column
            }
            LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
                item { Summary(d) }
                if (d.segments.isEmpty()) {
                    item { Text("Nicio pozitie salvata in ziua asta.", modifier = Modifier.padding(vertical = 16.dp)) }
                }
                items(d.segments) { SegmentRow(it) }
                item { Spacer(Modifier.padding(12.dp)) }
            }
        }
    }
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
private fun Summary(d: MainViewModel.DayView) {
    Card(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Column(Modifier.padding(12.dp)) {
            Text(
                d.date.format(DateTimeFormatter.ofPattern("EEEE, d MMMM", Locale("ro"))),
                style = MaterialTheme.typography.titleMedium
            )
            Row(Modifier.fillMaxWidth().padding(top = 6.dp)) {
                Total("Condus", d.totals[DriverStatus.DRIVING])
                Total("Munca", d.totals[DriverStatus.WORK])
                Total("Disponibil", d.totals[DriverStatus.AVAILABILITY])
            }
            Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
                Total("Pauza", d.totals[DriverStatus.REST])
                Total("Moto", d.motoMs.takeIf { it > 0 })
                Column(Modifier.width(110.dp)) {
                    Text("Km camion", style = MaterialTheme.typography.labelSmall)
                    Text(String.format(Locale.US, "%.0f", d.truckKm), fontFamily = FontFamily.Monospace)
                }
            }
        }
    }
}

@Composable
private fun Total(label: String, ms: Long?) {
    Column(Modifier.width(110.dp)) {
        Text(label, style = MaterialTheme.typography.labelSmall)
        Text(ms?.let { hm(it) } ?: "—", fontFamily = FontFamily.Monospace)
    }
}

@Composable
private fun SegmentRow(s: DayTimeline.Segment) {
    val zone = ZoneId.systemDefault()
    val time = HOUR.format(Instant.ofEpochMilli(s.start).atZone(zone)) + "–" + HOUR.format(Instant.ofEpochMilli(s.end).atZone(zone))
    val (icon, title, detail) = when (s) {
        is DayTimeline.Trip -> Triple(
            if (s.vehicle == DayTimeline.VehicleKind.MOTO) Icons.Filled.TwoWheeler else Icons.Filled.LocalShipping,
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
            (listOf(hm(s.end - s.start)) + activityText(s.activity)).joinToString(" · ")
        )
        is DayTimeline.NoSignal -> Triple(Icons.Filled.GpsOff, "Fara semnal GPS", hm(s.end - s.start))
    }
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.Top) {
        Text(time, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall, modifier = Modifier.width(92.dp))
        Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp))
        Column(Modifier.padding(start = 8.dp)) {
            Text(title, fontWeight = FontWeight.SemiBold)
            Text(detail, style = MaterialTheme.typography.bodySmall)
        }
    }
    HorizontalDivider()
}

private fun tripTitle(t: DayTimeline.Trip): String = when (t.vehicle) {
    DayTimeline.VehicleKind.MOTO -> "Moto" + (t.label?.let { " $it" } ?: "")
    DayTimeline.VehicleKind.TRUCK -> "Camion" + (t.label?.let { " $it" } ?: "") +
        (t.odometerKm?.let { String.format(Locale.US, " · %,d km", it).replace(',', '.') } ?: "")
    DayTimeline.VehicleKind.UNKNOWN -> "Deplasare"
}

private fun activityText(a: Map<DriverStatus, Long>): List<String> =
    listOf(
        DriverStatus.DRIVING to "Condus", DriverStatus.WORK to "Munca",
        DriverStatus.AVAILABILITY to "Disponibil", DriverStatus.REST to "Pauza"
    ).mapNotNull { (st, name) -> a[st]?.takeIf { it >= 60_000 }?.let { "$name ${hm(it)}" } }

private fun hm(ms: Long): String {
    val m = ms / 60_000
    return if (m < 60) "$m min" else "%dh%02d".format(m / 60, m % 60)
}
