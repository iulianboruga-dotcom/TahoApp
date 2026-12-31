package ro.upt.tahoapp.ui

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.platform.LocalClipboardManager
import android.widget.Toast
import android.content.Intent
import android.net.Uri
import android.os.Looper
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import ro.upt.tahoapp.data.Place
import ro.upt.tahoapp.domain.context.PlaceKinds
import ro.upt.tahoapp.export.PlacesKml
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** O pozitie primita in timp real, pe ecranul Locuri. */
private data class Fix(
    val time: Instant,
    val latitude: Double,
    val longitude: Double,
    val accuracyM: Float,
    val speedKmh: Double
)

/** Tipurile de loc; „Acasa” si „Parcare camion” pornesc regulile din docs/10 §12. */
private val KINDS = PlaceKinds.ALL.map { it to PlaceKinds.label(it) }

private fun kindLabel(kind: String) = KINDS.firstOrNull { it.first == kind }?.second ?: kind

private val FIX_TIME = DateTimeFormatter.ofPattern("HH:mm:ss").withZone(ZoneId.systemDefault())

private val GOOD = Color(0xFF2E7D32)
private val FAIR = Color(0xFFEF6C00)
private val POOR = Color(0xFFC62828)

private fun accuracyColor(m: Float) = when {
    m <= 10f -> GOOD
    m <= 25f -> FAIR
    else -> POOR
}

/**
 * Meniul Locuri: pozitia in timp real si locurile salvate.
 *
 * Pozitiile se cer la o secunda doar cat timp ecranul e deschis, independent
 * de monitorizare. Soferul asteapta o pozitie cu precizie buna, apasa pe ea si
 * o salveaza ca parcare, depozit sau alt loc. Locurile se pot redenumi, sterge,
 * deschide in Google Maps si exporta ca KML.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlacesScreen(viewModel: MainViewModel) {
    val context = LocalContext.current
    val places by viewModel.places.collectAsState()

    val fixes = remember { mutableStateListOf<Fix>() }
    var permissionMissing by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf<Fix?>(null) }
    var editing by remember { mutableStateOf<Place?>(null) }
    var deleting by remember { mutableStateOf<Place?>(null) }

    DisposableEffect(Unit) {
        val client = LocationServices.getFusedLocationProviderClient(context)
        val callback = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                val l = result.lastLocation ?: return
                fixes.add(
                    0,
                    Fix(
                        time = Instant.now(),
                        latitude = l.latitude,
                        longitude = l.longitude,
                        accuracyM = if (l.hasAccuracy()) l.accuracy else 999f,
                        speedKmh = if (l.hasSpeed()) l.speed * 3.6 else 0.0
                    )
                )
                while (fixes.size > MAX_FIXES) fixes.removeAt(fixes.lastIndex)
            }
        }
        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 1_000)
            .setMinUpdateIntervalMillis(1_000)
            .build()
        try {
            client.requestLocationUpdates(request, callback, Looper.getMainLooper())
        } catch (e: SecurityException) {
            permissionMissing = true
        }
        onDispose { client.removeLocationUpdates(callback) }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Locuri") },
                actions = { TextButton(onClick = { viewModel.exportPlaces() }) { Text("Export KML") } }
            )
        }
    ) { padding ->
        LazyColumn(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp)
        ) {
            item {
                Text("Pozitia in timp real", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Apasa pe o pozitie ca s-o salvezi, s-o denumesti sau sa-i copiezi coordonatele. Asteapta una verde — precizie sub 10 m.",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(bottom = 6.dp)
                )
            }
            if (permissionMissing) {
                item { Text("Aplicatia nu are permisiunea de locatie.", color = POOR) }
            } else if (fixes.isEmpty()) {
                item { Text("Se asteapta semnalul GPS...", style = MaterialTheme.typography.bodyMedium) }
            }
            items(fixes.take(VISIBLE_FIXES)) { fix -> FixRow(fix) { saving = fix } }

            item {
                HorizontalDivider(Modifier.padding(vertical = 12.dp))
                Text("Locuri salvate (${places.size})", style = MaterialTheme.typography.titleMedium)
                if (places.isEmpty()) {
                    Text("Niciun loc salvat inca.", style = MaterialTheme.typography.bodyMedium)
                }
            }
            items(places, key = { it.id }) { place ->
                PlaceRow(
                    place,
                    onMaps = {
                        context.startActivity(
                            Intent(Intent.ACTION_VIEW, Uri.parse(PlacesKml.mapsUrl(place.latitude, place.longitude)))
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    },
                    onEdit = { editing = place },
                    onDelete = { deleting = place }
                )
            }
        }
    }

    saving?.let { fix ->
        PlaceDialog(
            title = "Salveaza locul",
            subtitle = coords(fix.latitude, fix.longitude) + " · ±${fix.accuracyM.toInt()} m",
            warning = if (fix.accuracyM > 25f) "Precizie slaba. Asteapta o pozitie mai buna, daca poti." else null,
            initialName = "",
            initialKind = "PARCARE",
            onSave = { name, kind ->
                viewModel.savePlace(name, kind, fix.latitude, fix.longitude, fix.accuracyM)
                saving = null
            },
            onCancel = { saving = null },
            lat = fix.latitude,
            lon = fix.longitude
        )
    }

    editing?.let { place ->
        PlaceDialog(
            title = "Editeaza locul",
            subtitle = coords(place.latitude, place.longitude),
            warning = null,
            initialName = place.name,
            initialKind = place.kind,
            onSave = { name, kind ->
                viewModel.updatePlace(place.id, name, kind)
                editing = null
            },
            onCancel = { editing = null },
            lat = place.latitude,
            lon = place.longitude
        )
    }

    deleting?.let { place ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Stergi locul?") },
            text = { Text("„${place.name}” se sterge definitiv.") },
            confirmButton = {
                TextButton(onClick = { viewModel.deletePlace(place.id); deleting = null }) { Text("Sterge") }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Renunta") } }
        )
    }
}

@Composable
private fun FixRow(fix: Fix, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(FIX_TIME.format(fix.time), fontFamily = FontFamily.Monospace, modifier = Modifier.padding(end = 10.dp))
        Column(Modifier.weight(1f)) {
            Text(coords(fix.latitude, fix.longitude), style = MaterialTheme.typography.bodySmall)
            Text(String.format(Locale.US, "%.1f km/h", fix.speedKmh), style = MaterialTheme.typography.bodySmall)
        }
        Text(
            "±${fix.accuracyM.toInt()} m",
            color = accuracyColor(fix.accuracyM),
            fontWeight = FontWeight.Bold
        )
    }
    HorizontalDivider(color = Color.LightGray.copy(alpha = 0.4f))
}

@Composable
private fun PlaceRow(place: Place, onMaps: () -> Unit, onEdit: () -> Unit, onDelete: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Text(place.name, fontWeight = FontWeight.SemiBold)
        Text(
            kindLabel(place.kind) + " · " + coords(place.latitude, place.longitude) +
                " · ±${place.accuracyM.toInt()} m",
            style = MaterialTheme.typography.bodySmall
        )
        Row(Modifier.horizontalScroll(rememberScrollState())) {
            val clipboard = LocalClipboardManager.current
            val context = LocalContext.current
            TextButton(onClick = {
                clipboard.setText(AnnotatedString(coords(place.latitude, place.longitude)))
                Toast.makeText(context, "Coordonate copiate", Toast.LENGTH_SHORT).show()
            }) { Text("Copiaza") }
            TextButton(onClick = onMaps) { Text("Google Maps") }
            TextButton(onClick = onEdit) { Text("Editeaza") }
            TextButton(onClick = onDelete) { Text("Sterge") }
        }
    }
    HorizontalDivider(color = Color.LightGray.copy(alpha = 0.4f))
}

/**
 * Salvarea sau editarea unui loc. Cu [lat]/[lon], dialogul are si butoanele
 * „Copiaza coordonatele” (pentru Google Maps sau un mesaj) si „Google Maps”.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PlaceDialog(
    title: String,
    subtitle: String,
    warning: String?,
    initialName: String,
    initialKind: String,
    onSave: (name: String, kind: String) -> Unit,
    onCancel: () -> Unit,
    lat: Double? = null,
    lon: Double? = null
) {
    var name by remember { mutableStateOf(initialName) }
    var kind by remember { mutableStateOf(initialKind) }

    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(title) },
        text = {
            Column {
                Text(subtitle, style = MaterialTheme.typography.bodySmall)
                if (lat != null && lon != null) CoordActions(lat, lon)
                warning?.let { Text(it, color = FAIR, style = MaterialTheme.typography.bodySmall) }
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(60) },
                    label = { Text("Nume") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(top = 8.dp).horizontalScroll(rememberScrollState())
                ) {
                    KINDS.forEach { (k, label) ->
                        FilterChip(selected = kind == k, onClick = { kind = k }, label = { Text(label) })
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(name.trim(), kind) }) { Text("Salveaza") } },
        dismissButton = { TextButton(onClick = onCancel) { Text("Renunta") } }
    )
}

internal fun coords(lat: Double, lon: Double) = String.format(Locale.US, "%.6f, %.6f", lat, lon)

/**
 * „Copiaza” pune „lat, lon” in clipboard — se lipeste direct in cautarea din
 * Google Maps sau intr-un mesaj; „Google Maps” deschide locul.
 */
@Composable
internal fun CoordActions(lat: Double, lon: Double) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    Row {
        TextButton(onClick = {
            clipboard.setText(AnnotatedString(coords(lat, lon)))
            Toast.makeText(context, "Coordonate copiate: ${coords(lat, lon)}", Toast.LENGTH_SHORT).show()
        }) { Text("Copiaza coordonatele") }
        TextButton(onClick = {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse(PlacesKml.mapsUrl(lat, lon))).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }) { Text("Google Maps") }
    }
}

private const val MAX_FIXES = 30
private const val VISIBLE_FIXES = 8
