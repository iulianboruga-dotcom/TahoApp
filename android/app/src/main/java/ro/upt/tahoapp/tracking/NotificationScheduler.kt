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
import java.time.Instant

/**
 * Afiseaza avertizarile catre sofer.
 *
 * Primeste conditiile adevarate la momentul curent si emite notificare numai
 * pentru cele care nu erau adevarate la evaluarea precedenta.
 *
 * Doua masuri impiedica repetarea:
 *
 * 1. **Memoria supravietuieste repornirii serviciului.** Lista celor deja afisate
 *    se pastreaza in preferinte. Fara aceasta, fiecare dintre reporniri — au fost
 *    masurate paisprezece in zece zile — ar reemite tot ce este inca valabil.
 *
 * 2. **Interval minim intre doua notificari de acelasi tip.** Plasa de siguranta
 *    pentru cazul in care o cheie scapa totusi.
 *
 * Motivul pentru care lucrurile astea conteaza nu e estetic: cincizeci de
 * notificari pe zi invata utilizatorul sa le stearga fara sa le citeasca, inclusiv
 * pe cea care chiar conteaza — avertizarea cu cincisprezece minute inainte de
 * pauza obligatorie.
 */
class NotificationScheduler(private val context: Context) {

    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private val manager: NotificationManager
        get() = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    private var shown: Set<String>
        get() = prefs.getStringSet(KEY_SHOWN, emptySet()) ?: emptySet()
        set(value) {
            prefs.edit().putStringSet(KEY_SHOWN, value).apply()
        }

    fun process(warnings: List<DriverWarning>, now: Instant = Instant.now()) {
        val current = warnings.associateBy { it.key }
        val alreadyShown = shown

        (current.keys - alreadyShown).forEach { key ->
            val warning = current[key] ?: return@forEach
            if (withinCooldown(warning, now)) return@forEach

            show(warning)
            markShown(warning, now)
        }

        // Cheile care nu mai sunt valabile se uita, ca sa poata reaparea daca
        // situatia se repeta: o a doua pauza obligatorie e o avertizare noua.
        shown = current.keys
    }

    // ------------------------------------------------------------------- interne

    private fun withinCooldown(warning: DriverWarning, now: Instant): Boolean {
        val last = prefs.getLong(cooldownKey(warning), 0L)
        if (last == 0L) return false
        return Duration.between(Instant.ofEpochMilli(last), now) < COOLDOWN
    }

    private fun markShown(warning: DriverWarning, now: Instant) {
        prefs.edit().putLong(cooldownKey(warning), now.toEpochMilli()).apply()
    }

    /** Intervalul minim se aplica pe tipul avertizarii, nu pe cheia ei exacta. */
    private fun cooldownKey(warning: DriverWarning): String =
        "cooldown-" + warning.key.substringBeforeLast('-')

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
                "Depasirea a fost consemnata si ramane vizibila in aplicatie.",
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

    private companion object {
        const val PREFS = "tahoapp-notifications"
        const val KEY_SHOWN = "shown"

        /** Interval minim intre doua notificari de acelasi tip. */
        val COOLDOWN: Duration = Duration.ofMinutes(30)
    }
}
