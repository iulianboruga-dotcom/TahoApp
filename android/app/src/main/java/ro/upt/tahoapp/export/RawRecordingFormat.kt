package ro.upt.tahoapp.export

import java.text.Normalizer
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Formatul inregistrarilor brute de senzori: cel mult o jumatate de ora la frecventa maxima,
 * pornite manual din Setari, cu o eticheta aleasa de utilizator.
 *
 * Fiecare citire a unui senzor este un rand:
 *
 * ```
 * timp,t_s,senzor,x,y,z
 * 2026-12-27T10:15:03.123+00:00,0.0025,acc,0.41230,9.18110,3.57001
 * ```
 *
 * - `timp` — momentul citirii, UTC, cu milisecunde;
 * - `t_s` — secunde de la inceputul inregistrarii, cu rezolutie de 0,1 ms,
 *   pentru calculele de frecventa (spectru, turatie);
 * - `senzor` — `acc` (accelerometru, m/s², include gravitatia) sau
 *   `giro` (giroscop, rad/s);
 * - `x,y,z` — axele telefonului.
 *
 * Accelerometrul si giroscopul au fiecare ritmul lor; randurile lor se
 * intercaleaza in ordinea sosirii.
 *
 * Numele fisierului poarta eticheta si momentul pornirii, in ora locala:
 * `TahoApp-brut-Ralanti-camion-2026-12-27_10-15-03.csv`.
 */
object RawRecordingFormat {

    const val HEADER = "timp,t_s,senzor,x,y,z"
    const val ACC = "acc"
    const val GYRO = "giro"

    /** Duratele oferite in Setari, in secunde. */
    val DURATIONS_S = listOf(30, 60, 300, 900, 1800)

    /**
     * Limita: o jumatate de ora — destul pentru plecarea de acasa, drumul cu
     * motocicleta si urcarea in camion. La ~400 Hz pe doi senzori, ~3 MB pe minut,
     * deci ~100 MB pentru 30 de minute.
     */
    const val MAX_DURATION_S = 1800

    /** Etichetele propuse; se poate scrie oricare alta. */
    val PRESET_LABELS = listOf("600", "125", "Ralanti camion", "Autostrada")

    private const val MAX_LABEL = 40
    private const val NO_LABEL = "fara-eticheta"

    private val NAME_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss", Locale.ROOT)
    private val ROW_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSSxxx", Locale.ROOT)
        .withZone(ZoneOffset.UTC)

    /**
     * Eticheta, curatata pentru un nume de fisier: fara diacritice, spatiile
     * devin cratime, raman doar litere, cifre, `-` si `_`.
     */
    fun sanitizeLabel(raw: String): String {
        val plain = Normalizer.normalize(raw.trim(), Normalizer.Form.NFD)
            .replace(Regex("\\p{M}+"), "")
        val cleaned = plain
            .replace(Regex("\\s+"), "-")
            .replace(Regex("[^A-Za-z0-9_-]"), "")
            .replace(Regex("-{2,}"), "-")
            .trim('-', '_')
            .take(MAX_LABEL)
            .trimEnd('-', '_')
        return cleaned.ifEmpty { NO_LABEL }
    }

    fun fileName(label: String, start: Instant, zone: ZoneId): String =
        "TahoApp-brut-${sanitizeLabel(label)}-${NAME_TIME.format(start.atZone(zone))}.csv"

    /** Durata ceruta, adusa intre 1 secunda si [MAX_DURATION_S]. */
    fun clampDuration(seconds: Int): Int = seconds.coerceIn(1, MAX_DURATION_S)

    /**
     * Un rand.
     *
     * @param wallMs momentul citirii, milisecunde UTC
     * @param elapsedS secunde de la pornirea inregistrarii
     */
    fun row(wallMs: Long, elapsedS: Double, sensor: String, x: Float, y: Float, z: Float): String =
        ROW_TIME.format(Instant.ofEpochMilli(wallMs)) + "," +
            String.format(Locale.ROOT, "%.4f", elapsedS) + "," +
            sensor + "," +
            String.format(Locale.ROOT, "%.5f,%.5f,%.5f", x, y, z)

    /** Frecventa medie realizata, in citiri pe secunda. */
    fun rateHz(samples: Long, seconds: Double): Int =
        if (seconds <= 0.0) 0 else Math.round(samples / seconds).toInt()
}
