package ro.upt.tahoapp

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager

class TahoApplication : Application() {

    override fun onCreate() {
        super.onCreate()

        val channel = NotificationChannel(
            CHANNEL_ID,
            "Monitorizare condus",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Notificarea permanenta afisata cat timp inregistrarea este activa"
        }

        // Canal separat pentru avertizari: acestea trebuie sa fie vizibile si
        // sonore, spre deosebire de notificarea permanenta a serviciului, care
        // ramane discreta.
        val warnings = NotificationChannel(
            WARNING_CHANNEL_ID,
            "Avertizari privind timpul de condus",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Avertizari inainte de pauza obligatorie si de limitele zilnice"
            enableVibration(true)
        }

        // Intrebarile despre vehicul: motocicleta aleasa, sosirea la camion.
        val context = NotificationChannel(
            CONTEXT_CHANNEL_ID,
            "Vehicul si locuri",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "Pe ce motocicleta esti, sosirea la camion"
        }

        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(channel)
        manager.createNotificationChannel(warnings)
        manager.createNotificationChannel(context)
    }

    companion object {
        const val CHANNEL_ID = "tracking"
        const val WARNING_CHANNEL_ID = "warnings"
        const val CONTEXT_CHANNEL_ID = "context"
    }
}
