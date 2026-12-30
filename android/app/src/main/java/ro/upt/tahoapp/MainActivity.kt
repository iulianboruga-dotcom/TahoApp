package ro.upt.tahoapp

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.MaterialTheme
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import ro.upt.tahoapp.ui.MainScreen
import ro.upt.tahoapp.ui.MainViewModel

class MainActivity : ComponentActivity() {

    // Tipul este declarat explicit pentru ca lambda se refera la aceeasi proprietate
    // (cere permisiunea de fundal dupa acordarea celei de baza), ceea ce ar duce
    // la o inferenta de tip recursiva.
    private val permissionLauncher: ActivityResultLauncher<Array<String>> =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
            val fineGranted = result[Manifest.permission.ACCESS_FINE_LOCATION] == true
            if (fineGranted) requestBackgroundLocation()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleIntent(intent)
        setContent {
            MaterialTheme {
                val viewModel: MainViewModel = viewModel()
                MainScreen(
                    viewModel = viewModel,
                    onRequestPermissions = { requestPermissions() }
                )
            }
        }
        requestPermissions()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    /** Notificarea „ai ajuns la camion” deschide dialogul cu matricula si kilometrii. */
    private fun handleIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(EXTRA_TRUCK_PROMPT, false) == true) {
            intent.removeExtra(EXTRA_TRUCK_PROMPT)
            truckPrompt.value = true
        }
    }

    private fun requestPermissions() {
        val needed = mutableListOf<String>()

        if (!hasPermission(Manifest.permission.ACCESS_FINE_LOCATION)) {
            needed += Manifest.permission.ACCESS_FINE_LOCATION
            needed += Manifest.permission.ACCESS_COARSE_LOCATION
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !hasPermission(Manifest.permission.POST_NOTIFICATIONS)
        ) {
            needed += Manifest.permission.POST_NOTIFICATIONS
        }

        if (needed.isNotEmpty()) {
            permissionLauncher.launch(needed.toTypedArray())
        } else {
            requestBackgroundLocation()
        }
    }

    /**
     * Incepand cu Android 10, permisiunea de localizare in fundal se cere
     * separat, dupa ce a fost acordata cea de localizare obisnuita.
     */
    private fun requestBackgroundLocation() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
            !hasPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
        ) {
            permissionLauncher.launch(arrayOf(Manifest.permission.ACCESS_BACKGROUND_LOCATION))
        }
    }

    private fun hasPermission(permission: String) =
        ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

    companion object {
        const val EXTRA_TRUCK_PROMPT = "truckPrompt"

        /** Cerere in asteptare de a deschide dialogul camionului; interfata o preia si o sterge. */
        val truckPrompt = kotlinx.coroutines.flow.MutableStateFlow(false)
    }
}
