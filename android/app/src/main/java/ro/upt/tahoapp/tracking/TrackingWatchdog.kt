package ro.upt.tahoapp.tracking

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import ro.upt.tahoapp.data.local.AppPreferences
import java.util.concurrent.TimeUnit

/**
 * Verifica periodic daca serviciul de monitorizare mai ruleaza si il reporneste.
 *
 * Masuratorile pe zece zile au aratat paisprezece intreruperi, insumand cinci ore
 * fara inregistrare: sistemul opreste serviciul cand memoria e ceruta de alte
 * aplicatii sau cand economisirea de baterie o impune, in ciuda notificarii
 * permanente si a indicatorului START_STICKY.
 *
 * Repornirea are loc **numai daca utilizatorul nu a oprit el insusi monitorizarea**.
 * Distinctia se face prin [AppPreferences.trackingDesired]: o aplicatie care
 * reporneste ceva ce ai oprit intentionat e mai suparatoare decat una care se opreste.
 */
class TrackingWatchdogWorker(
    context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val prefs = AppPreferences(applicationContext)

        if (prefs.trackingDesired && !TrackingService.isRunning.value) {
            TrackingService.start(applicationContext)
        }
        return Result.success()
    }
}

object TrackingWatchdog {

    private const val NAME = "tracking-watchdog"

    /**
     * Intervalul minim acceptat de WorkManager pentru o sarcina periodica este de
     * cincisprezece minute. Este suficient: o intrerupere mai scurta nu produce
     * pierderi semnificative, iar una mai lunga ar fi oricum vizibila in date.
     */
    fun schedule(context: Context) {
        val request = PeriodicWorkRequestBuilder<TrackingWatchdogWorker>(15, TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().build())
            .build()

        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            request
        )
    }

    fun cancel(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(NAME)
    }
}
