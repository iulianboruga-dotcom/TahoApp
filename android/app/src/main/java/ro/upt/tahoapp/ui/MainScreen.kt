package ro.upt.tahoapp.ui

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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import ro.upt.tahoapp.data.Segment
import ro.upt.tahoapp.data.durationMs
import ro.upt.tahoapp.export.CsvExporter
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val TIME_FORMAT = DateTimeFormatter.ofPattern("dd.MM  HH:mm:ss").withZone(ZoneId.systemDefault())
private val DRIVING_COLOR = Color(0xFF2E7D32)
private val REST_COLOR = Color(0xFF1565C0)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
    viewModel: MainViewModel,
    onRequestPermissions: () -> Unit
) {
    val segments by viewModel.segments.collectAsState()
    val isRunning by viewModel.isRunning.collectAsState()
    val pointCount by viewModel.pointCount.collectAsState()
    val exportFiles by viewModel.exportFiles.collectAsState()
    val message by viewModel.message.collectAsState()

    val snackbar = remember { SnackbarHostState() }

    // Ceas care reimprospateaza durata perioadei in curs.
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            delay(1000)
        }
    }

    LaunchedEffect(message) {
        message?.let {
            snackbar.showSnackbar(it)
            viewModel.consumeMessage()
        }
    }

    Scaffold(
        topBar = { TopAppBar(title = { Text("TahoApp - prototip") }) },
        snackbarHost = { SnackbarHost(snackbar) }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp)
        ) {
            CurrentStatusCard(segments.firstOrNull { it.endUtc == null }, isRunning, now)

            Spacer(Modifier.height(12.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = {
                        if (isRunning) viewModel.stopTracking() else {
                            onRequestPermissions()
                            viewModel.startTracking()
                        }
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Text(if (isRunning) "Opreste" else "Porneste")
                }
                OutlinedButton(onClick = { viewModel.exportSegments() }, modifier = Modifier.weight(1f)) {
                    Text("CSV perioade")
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { viewModel.exportPoints() }, modifier = Modifier.weight(1f)) {
                    Text("CSV pozitii")
                }
                TextButton(onClick = { viewModel.clearData() }, modifier = Modifier.weight(1f)) {
                    Text("Sterge istoricul")
                }
            }

            Text(
                text = "$pointCount pozitii inregistrate  |  ${segments.size} perioade",
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(vertical = 4.dp)
            )

            HorizontalDivider()

            LazyColumn(modifier = Modifier.weight(1f)) {
                item {
                    Text(
                        "Istoric",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(vertical = 8.dp)
                    )
                }

                if (segments.isEmpty()) {
                    item {
                        Text(
                            "Nicio inregistrare inca. Apasa Porneste si condu cateva minute.",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(vertical = 16.dp)
                        )
                    }
                }

                items(segments) { segment -> SegmentRow(segment, now) }

                if (exportFiles.isNotEmpty()) {
                    item {
                        Column(modifier = Modifier.padding(top = 20.dp, bottom = 4.dp)) {
                            Text("Fisiere generate", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "Salvate si in folderul Descarcari al telefonului",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                    items(exportFiles) { file ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(file.name, style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    "${file.length() / 1024} KB",
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                            TextButton(onClick = { viewModel.open(file) }) { Text("Deschide") }
                            TextButton(onClick = { viewModel.share(file) }) { Text("Trimite") }
                        }
                        HorizontalDivider(color = Color.LightGray.copy(alpha = 0.4f))
                    }
                }
            }
        }
    }
}

@Composable
private fun CurrentStatusCard(open: Segment?, isRunning: Boolean, now: Long) {
    val driving = open?.type == "DRIVING"
    val color = when {
        !isRunning -> Color.Gray
        driving -> DRIVING_COLOR
        else -> REST_COLOR
    }
    val label = when {
        !isRunning -> "Oprit"
        driving -> "CONDUC"
        else -> "REPAUS"
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = color)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(label, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Text(
                text = if (open != null && isRunning) {
                    CsvExporter.formatDuration(open.durationMs(now))
                } else "--:--",
                color = Color.White,
                fontSize = 44.sp,
                fontFamily = FontFamily.Monospace
            )
            if (open != null && isRunning) {
                Text(
                    "de la ${TIME_FORMAT.format(Instant.ofEpochMilli(open.startUtc))}",
                    color = Color.White.copy(alpha = 0.85f),
                    fontSize = 12.sp
                )
            }
        }
    }
}

@Composable
private fun SegmentRow(segment: Segment, now: Long) {
    val driving = segment.type == "DRIVING"
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .height(40.dp)
                .background(
                    if (driving) DRIVING_COLOR else REST_COLOR,
                    RoundedCornerShape(2.dp)
                )
                .padding(horizontal = 2.dp)
        )
        Spacer(Modifier.height(0.dp))
        Column(Modifier.weight(1f).padding(start = 10.dp)) {
            Text(
                text = if (driving) "Condus" else "Repaus",
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = TIME_FORMAT.format(Instant.ofEpochMilli(segment.startUtc)) +
                    "  ->  " +
                    (segment.endUtc?.let { TIME_FORMAT.format(Instant.ofEpochMilli(it)) } ?: "in curs"),
                style = MaterialTheme.typography.bodySmall
            )
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(
                CsvExporter.formatDuration(segment.durationMs(now)),
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold
            )
            if (driving) {
                Text(
                    "%.1f km".format(segment.distanceMeters / 1000.0),
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
    }
    HorizontalDivider(color = Color.LightGray.copy(alpha = 0.4f))
}
