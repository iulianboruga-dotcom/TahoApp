package ro.upt.tahoapp.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.runtime.mutableStateListOf
import ro.upt.tahoapp.domain.model.DriverStatus
import ro.upt.tahoapp.domain.projection.Gap
import ro.upt.tahoapp.domain.projection.Gaps
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Intrebarea de la prima pornire (CF28).
 *
 * Se pune intai intrebarea simpla; abia daca raspunsul e afirmativ se cer
 * valorile. Refuzul este un raspuns valid: aplicatia porneste cu contoarele
 * la zero si marcheaza limitele saptamanale ca orientative (CF31).
 */
@Composable
fun HistoryDialog(
    onDeclare: (currentWeekHours: Double, previousWeekHours: Double) -> Unit,
    onSkip: () -> Unit
) {
    var asking by remember { mutableStateOf(true) }
    var currentWeek by remember { mutableStateOf("") }
    var previousWeek by remember { mutableStateOf("") }

    if (asking) {
        AlertDialog(
            onDismissRequest = { },
            title = { Text("Ore conduse anterior") },
            text = {
                Text(
                    "Aplicatia nu stie cate ore ai condus inainte de instalare. " +
                        "Vrei sa le introduci acum? Fara ele, limitele saptamanale " +
                        "vor fi orientative in primele doua saptamani."
                )
            },
            confirmButton = { TextButton(onClick = { asking = false }) { Text("Da, introduc") } },
            dismissButton = { TextButton(onClick = onSkip) { Text("Nu, incep de la zero") } }
        )
    } else {
        AlertDialog(
            onDismissRequest = { },
            title = { Text("Cate ore ai condus?") },
            text = {
                Column {
                    OutlinedTextField(
                        value = currentWeek,
                        onValueChange = { currentWeek = it.filter { c -> c.isDigit() || c == '.' } },
                        label = { Text("Saptamana curenta (ore)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = previousWeek,
                        onValueChange = { previousWeek = it.filter { c -> c.isDigit() || c == '.' } },
                        label = { Text("Saptamana precedenta (ore)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
                    )
                    Text(
                        "Saptamana se socoteste de luni pana duminica, in ora UTC.",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    onDeclare(
                        currentWeek.toDoubleOrNull() ?: 0.0,
                        previousWeek.toDoubleOrNull() ?: 0.0
                    )
                }) { Text("Salveaza") }
            },
            dismissButton = { TextButton(onClick = onSkip) { Text("Renunta") } }
        )
    }
}

/**
 * Deschiderea unei ture (CF38 - CF41): vehicul si kilometraj.
 *
 * Kilometrajul nu e o formalitate: comparat cu distanta masurata prin GPS,
 * arata perioadele in care aplicatia nu a inregistrat — telefon descarcat,
 * serviciu oprit de sistem, sau pornire uitata (CF43).
 */
@Composable
fun ShiftStartDialog(
    initialPlate: String,
    initialOdometer: Int,
    onStart: (plate: String, odometerKm: Int) -> Unit,
    onCancel: () -> Unit,
    title: String = "Incepe tura",
    confirmLabel: String = "Porneste"
) {
    var plate by remember { mutableStateOf(initialPlate) }
    var odometer by remember { mutableStateOf(if (initialOdometer > 0) initialOdometer.toString() else "") }

    val odometerValue = odometer.toIntOrNull()
    val goesBackwards = odometerValue != null && initialOdometer > 0 && odometerValue < initialOdometer

    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(title) },
        text = {
            Column {
                OutlinedTextField(
                    value = plate,
                    onValueChange = { plate = it.uppercase() },
                    label = { Text("Numar de inmatriculare") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = odometer,
                    onValueChange = { odometer = it.filter(Char::isDigit) },
                    label = { Text("Kilometraj") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
                )
                if (goesBackwards) {
                    Text(
                        "Kilometrajul este mai mic decat cel de la tura precedenta " +
                            "($initialOdometer km). Poti continua, dar verifica valoarea.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = plate.isNotBlank(),
                onClick = { onStart(plate.trim(), odometerValue ?: 0) }
            ) { Text(confirmLabel) }
        },
        dismissButton = { TextButton(onClick = onCancel) { Text("Renunta") } }
    )
}

/** Inchiderea turei: kilometrajul final (CF40). */
@Composable
fun ShiftEndDialog(
    initialOdometer: Int,
    onEnd: (odometerKm: Int) -> Unit,
    onCancel: () -> Unit
) {
    var odometer by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text("Incheie tura") },
        text = {
            Column {
                OutlinedTextField(
                    value = odometer,
                    onValueChange = { odometer = it.filter(Char::isDigit) },
                    label = { Text("Kilometraj la final") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (initialOdometer > 0) {
                    val diff = (odometer.toIntOrNull() ?: 0) - initialOdometer
                    if (diff > 0) {
                        Text(
                            "Parcurs in aceasta tura: $diff km",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(top = 8.dp)
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onEnd(odometer.toIntOrNull() ?: 0) }) { Text("Incheie") }
        },
        dismissButton = { TextButton(onClick = onCancel) { Text("Renunta") } }
    )
}

/* --------------------------------------------------- introducere manuala */

/** Un rand din introducerea manuala: activitatea si ora la care se termina. */
private data class EntryRow(val status: DriverStatus, val endText: String)

/**
 * Introducerea manuala, ca la reintroducerea cartelei in tahograf.
 *
 * Intervalul fara date se imparte in una sau mai multe activitati. Implicit,
 * tot intervalul este repaus — cazul obisnuit, noaptea intre doua ture.
 * Fiecare activitate in afara de ultima are o ora de sfarsit; ultima se
 * termina odata cu intervalul. Orele trec peste miezul noptii: „05:30” dupa
 * o seara inseamna dimineata urmatoare.
 *
 * Condusul nu se poate declara — el se masoara.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ManualEntryDialog(
    gap: Gap,
    beforeStart: Boolean,
    onConfirm: (List<Pair<DriverStatus, Instant?>>) -> Unit,
    onCancel: () -> Unit
) {
    val zone = ZoneId.systemDefault()
    val rows = remember { mutableStateListOf(EntryRow(DriverStatus.REST, "")) }
    var error by remember { mutableStateOf<String?>(null) }

    fun resolve(): List<Pair<DriverStatus, Instant?>>? {
        val result = mutableListOf<Pair<DriverStatus, Instant?>>()
        var previous = gap.start
        rows.forEachIndexed { i, row ->
            if (i == rows.lastIndex) {
                result += row.status to null
            } else {
                val parts = row.endText.trim().split(":")
                val h = parts.getOrNull(0)?.toIntOrNull()
                val m = parts.getOrNull(1)?.toIntOrNull() ?: 0
                if (h == null || h !in 0..23 || m !in 0..59) return null
                val end = Gaps.resolveEnd(previous, h, m, zone)
                result += row.status to end
                previous = end
            }
        }
        return result
    }

    AlertDialog(
        onDismissRequest = { },
        title = { Text("Introducere manuala") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    "Nu exista date de la ${ENTRY_FORMAT.format(gap.start)} pana la " +
                        (if (beforeStart) "acum" else ENTRY_FORMAT.format(gap.end)) + ". " +
                        "Ce ai facut in acest interval?",
                    style = MaterialTheme.typography.bodyMedium
                )
                if (gap.automatic) {
                    Text(
                        "Inregistrarea s-a intrerupt: telefonul a oprit aplicatia sau s-a descarcat.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }

                rows.forEachIndexed { i, row ->
                    Column(Modifier.padding(top = 12.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Gaps.DECLARABLE.forEach { status ->
                                FilterChip(
                                    selected = row.status == status,
                                    onClick = { rows[i] = row.copy(status = status) },
                                    label = { Text(status.label()) }
                                )
                            }
                        }
                        if (i < rows.lastIndex) {
                            OutlinedTextField(
                                value = row.endText,
                                onValueChange = { v ->
                                    rows[i] = row.copy(endText = v.filter { it.isDigit() || it == ':' }.take(5))
                                },
                                label = { Text("pana la ora (HH:MM)") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                        } else {
                            Text(
                                if (beforeStart) "pana acum" else "pana la ${ENTRY_FORMAT.format(gap.end)}",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                }

                Row(Modifier.padding(top = 8.dp)) {
                    TextButton(onClick = { rows.add(EntryRow(DriverStatus.WORK, "")) }) {
                        Text("+ Adauga activitate")
                    }
                    if (rows.size > 1) {
                        TextButton(onClick = { rows.removeAt(rows.lastIndex) }) { Text("Sterge ultima") }
                    }
                }

                error?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val choices = resolve()
                val checkGap = if (beforeStart) gap.copy(end = Instant.now()) else gap
                when {
                    choices == null -> error = "Scrie orele sub forma HH:MM."
                    Gaps.segments(checkGap, choices) == null ->
                        error = "Orele trebuie sa fie in ordine si in interiorul intervalului."
                    else -> onConfirm(choices)
                }
            }) { Text(if (beforeStart) "Salveaza si porneste" else "Salveaza") }
        },
        dismissButton = { TextButton(onClick = onCancel) { Text("Renunta") } }
    )
}

private val ENTRY_FORMAT: DateTimeFormatter =
    DateTimeFormatter.ofPattern("dd.MM HH:mm").withZone(ZoneId.systemDefault())
