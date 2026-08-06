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

        (getSystemService(NotificationManager::class.java)).createNotificationChannel(channel)
    }

    companion object {
        const val CHANNEL_ID = "tracking"
    }
}
