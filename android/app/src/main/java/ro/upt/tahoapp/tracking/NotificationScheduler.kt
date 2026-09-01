package ro.upt.tahoapp.tracking

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import ro.upt.tahoapp.MainActivity
import ro.upt.tahoapp.TahoApplication
import ro.upt.tahoapp.domain.model.ViolationType
import ro.upt.tahoapp.domain.notifications.DriverWarning
import java.time.Duration

/**
 * Afiseaza avertizarile catre sofer.
 *
 * Primeste lista conditiilor adevarate la momentul curent si emite notificare
 * numai pentru cele care nu erau adevarate la evaluarea precedenta. Astfel
 * avertizarea apare o singura data la trecerea pragului, dar reapare daca
 * pragul e depasit din nou dupa o pauza.
 *
 * Textele sunt formate aici, nu in stratul de domeniu: acolo se transmite
 * doar faptul si datele lui.
 */
class NotificationScheduler(private val context: Context) {

    private var shown: Set<String> = emptySet()

    private val manager: NotificationManager
        get() = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    fun process(warnings: List<DriverWarning>) {
        val current = warnings.associateBy { it.key }

        (current.keys - shown).forEach { key ->
            current[key]?.let { show(it) }
        }

        shown = current.keys
    }

    /** La oprirea monitorizarii se uita ce s-a afisat, ca la reluare sa se reevalueze. */
    fun reset() {
        shown = emptySet()
    }

    private fun show(warning: DriverWarning) {
        val (title, text, urgent) = describe(warning)

        val intent = PendingIntent.getActivity(
            context, 0,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, TahoApplication.WARNING_CHANNEL_ID)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setContentIntent(intent)
            .setAutoCancel(true)
            .setPriority(
                if (urgent) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT
            )
            .build()

        runCatching { manager.notify(warning.key.hashCode(), notification) }
    }

    private fun describe(warning: DriverWarning): Triple<String, String, Boolean> = when (warning) {

        is DriverWarning.ContinuousDrivingApproaching -> Triple(
            "Pauza se apropie",
            "Mai poti conduce ${warning.remaining.short()} pana la pauza obligatorie de 45 de minute.",
            warning.thresholdMinutes <= 15
        )

        DriverWarning.ContinuousDrivingDue -> Triple(
            "Pauza este obligatorie",
            "Ai condus 4 ore si jumatate fara pauza. Opreste si odihneste-te 45 de minute, " +
                "sau 15 minute acum si 30 mai tarziu.",
            true
        )

        is DriverWarning.DailyDrivingApproaching -> Triple(
            "Limita zilnica se apropie",
            "Mai poti conduce ${warning.remaining.short()} astazi.",
            warning.thresholdMinutes <= 30
        )

        DriverWarning.DailyDrivingDue -> Triple(
            "Limita zilnica atinsa",
            "Ai atins timpul maxim de conducere pe ziua de azi. Urmeaza repausul zilnic.",
            true
        )

        is DriverWarning.BreakCompleted -> Triple(
            "Pauza este completa",
            "Ai odihnit 45 de minute. Contorul de condus continuu a fost resetat.",
            false
        )

        is DriverWarning.LimitExceeded -> Triple(
            "Limita depasita",
            "${warning.type.describe()} — depasire cu ${warning.exceededBy.short()}. " +
                "Depasirea a fost consemnata.",
            true
        )
    }

    private fun ViolationType.describe(): String = when (this) {
        ViolationType.CONTINUOUS_DRIVING -> "Condus continuu peste 4 ore si jumatate"
        ViolationType.DAILY_DRIVING -> "Conducere zilnica peste limita"
        ViolationType.WEEKLY_DRIVING -> "Conducere saptamanala peste 56 de ore"
        ViolationType.BIWEEKLY_DRIVING -> "Conducere peste 90 de ore in doua saptamani"
        ViolationType.INSUFFICIENT_DAILY_REST -> "Repaus zilnic insuficient"
        ViolationType.INSUFFICIENT_WEEKLY_REST -> "Repaus saptamanal insuficient"
    }

    private fun Duration.short(): String {
        val minutes = coerceAtLeast(Duration.ZERO).toMinutes()
        return if (minutes >= 60) "%d h %02d min".format(minutes / 60, minutes % 60)
        else "$minutes min"
    }
}
