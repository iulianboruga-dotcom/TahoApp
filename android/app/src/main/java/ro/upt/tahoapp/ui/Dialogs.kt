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
    onCancel: () -> Unit
) {
    var plate by remember { mutableStateOf(initialPlate) }
    var odometer by remember { mutableStateOf(if (initialOdometer > 0) initialOdometer.toString() else "") }

    val odometerValue = odometer.toIntOrNull()
    val goesBackwards = odometerValue != null && initialOdometer > 0 && odometerValue < initialOdometer

    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text("Incepe tura") },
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
            ) { Text("Porneste") }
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
