package ro.upt.tahoapp.tracking

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import ro.upt.tahoapp.MainActivity
import ro.upt.tahoapp.R
import ro.upt.tahoapp.TahoApplication

/**
 * Intrebarile puse de aplicatie la momentele-cheie ale zilei:
 *
 * - **pe motocicleta** — cate un buton mare pentru fiecare motocicleta definita
 *   in Setari („600”, „125”); se apasa cu manusile, fara nimic de scris. Daca
 *   e ignorata, cursa ramane „Moto”;
 * - **la camion** — la sosirea cu motocicleta in parcarea camionului: atingerea
 *   deschide matricula si kilometrajul.
 */
class ContextNotifier(private val context: Context) {

    private val manager: NotificationManager
        get() = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    fun askMoto(startUtc: Long, names: List<String>) {
        if (names.isEmpty()) return
        val builder = NotificationCompat.Builder(context, TahoApplication.CONTEXT_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_truck)
            .setContentTitle("Pe motocicleta")
            .setContentText("Cu care? Nu se pune pe tahograf.")
            .setAutoCancel(true)
            .setTimeoutAfter(30 * 60_000L)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
        names.take(3).forEachIndexed { i, name ->
            val intent = Intent(context, ContextActionReceiver::class.java).apply {
                action = ContextActionReceiver.ACTION_MOTO
                putExtra(ContextActionReceiver.EXTRA_LABEL, name)
                putExtra(ContextActionReceiver.EXTRA_TIME, startUtc)
            }
            val pending = PendingIntent.getBroadcast(
                context, REQUEST_MOTO + i, intent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            builder.addAction(0, name, pending)
        }
        manager.notify(MOTO_ID, builder.build())
    }

    fun askTruck() {
        val intent = Intent(context, MainActivity::class.java).apply {
            putExtra(MainActivity.EXTRA_TRUCK_PROMPT, true)
            addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        val pending = PendingIntent.getActivity(
            context, REQUEST_TRUCK, intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val n = NotificationCompat.Builder(context, TahoApplication.CONTEXT_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_truck)
            .setContentTitle("Ai ajuns la camion")
            .setContentText("Atinge pentru matricula si kilometri")
            .setContentIntent(pending)
            .setAutoCancel(true)
            .setTimeoutAfter(2 * 3_600_000L)
            .build()
        manager.notify(TRUCK_ID, n)
    }

    /** GPS-ul pare blocat: nicio pozitie precisa de 10 minute, desi telefonul se deplaseaza. */
    fun warnGpsStalled() {
        val pending = PendingIntent.getActivity(
            context, REQUEST_GPS, Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val text = "De 10 minute nu mai vine nicio pozitie precisa, desi te deplasezi. " +
            "Reporneste telefonul (sau opreste si porneste Locatia) — altfel condusul nu se mai inregistreaza."
        val n = NotificationCompat.Builder(context, TahoApplication.WARNING_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_truck)
            .setContentTitle("GPS-ul pare blocat")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(pending)
            .setAutoCancel(true)
            .build()
        manager.notify(GPS_ID, n)
    }

    companion object {
        const val GPS_ID = 2003
        private const val REQUEST_GPS = 500
        const val MOTO_ID = 2001
        const val TRUCK_ID = 2002
        private const val REQUEST_MOTO = 300
        private const val REQUEST_TRUCK = 400
    }
}
