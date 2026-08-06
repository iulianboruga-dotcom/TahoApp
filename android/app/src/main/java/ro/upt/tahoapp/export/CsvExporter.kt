package ro.upt.tahoapp.export

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import ro.upt.tahoapp.data.AppDatabase
import ro.upt.tahoapp.data.durationMs
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Genereaza fisierele CSV cu istoricul inregistrat si le pune la dispozitie
 * pentru descarcare / trimitere prin Intent de tip SEND.
 */
object CsvExporter {

    private val TIMESTAMP = DateTimeFormatter
        .ofPattern("yyyy-MM-dd HH:mm:ss")
        .withZone(ZoneId.systemDefault())

    private val FILE_STAMP = DateTimeFormatter
        .ofPattern("yyyyMMdd-HHmmss")
        .withZone(ZoneId.systemDefault())

    private fun exportDir(context: Context): File =
        File(context.getExternalFilesDir(null), "export").apply { mkdirs() }

    /** Fisierele generate anterior, cel mai recent primul. */
    fun existingFiles(context: Context): List<File> =
        exportDir(context).listFiles()
            ?.filter { it.extension.equals("csv", ignoreCase = true) }
            ?.sortedByDescending { it.lastModified() }
            ?: emptyList()

    /** CSV cu perioadele de condus si repaus. */
    suspend fun exportSegments(context: Context): File {
        val segments = AppDatabase.get(context).segmentDao().getAll().sortedBy { it.startUtc }
        val now = System.currentTimeMillis()

        val file = File(exportDir(context), "perioade-${FILE_STAMP.format(Instant.now())}.csv")

        file.bufferedWriter().use { out ->
            out.write("id;tip;inceput;sfarsit;durata;durata_minute;distanta_km;viteza_max_kmh;puncte\n")
            segments.forEach { s ->
                val durationMs = s.durationMs(now)
                out.write(
                    listOf(
                        s.id,
                        if (s.type == "DRIVING") "Condus" else "Repaus",
                        TIMESTAMP.format(Instant.ofEpochMilli(s.startUtc)),
                        s.endUtc?.let { TIMESTAMP.format(Instant.ofEpochMilli(it)) } ?: "in curs",
                        formatDuration(durationMs),
                        durationMs / 60_000,
                        num(s.distanceMeters / 1000.0, 2),
                        num(s.maxSpeedKmh, 1),
                        s.pointCount
                    ).joinToString(";") + "\n"
                )
            }
        }
        return file
    }

    /** CSV cu toate pozitiile brute primite de la Location API. */
    suspend fun exportPoints(context: Context): File {
        val points = AppDatabase.get(context).locationPointDao().getAll()
        val file = File(exportDir(context), "pozitii-${FILE_STAMP.format(Instant.now())}.csv")

        file.bufferedWriter().use { out ->
            out.write("id;timp;latitudine;longitudine;viteza_kmh;precizie_m;altitudine_m;directie;id_perioada\n")
            points.forEach { p ->
                out.write(
                    listOf(
                        p.id,
                        TIMESTAMP.format(Instant.ofEpochMilli(p.timeUtc)),
                        num(p.latitude, 6),
                        num(p.longitude, 6),
                        num(p.speedKmh, 1),
                        num(p.accuracyMeters.toDouble(), 1),
                        num(p.altitude, 1),
                        num(p.bearing.toDouble(), 0),
                        p.segmentId ?: ""
                    ).joinToString(";") + "\n"
                )
            }
        }
        return file
    }

    /** Deschide fereastra de partajare / salvare pentru un fisier deja generat. */
    fun share(context: Context, file: File) {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/csv"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, file.name)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(
            Intent.createChooser(intent, "Salveaza sau trimite ${file.name}")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

    /** Durata sub forma HH:MM:SS. */
    /**
     * Numar cu virgula zecimala. Excel in setare romaneasca nu recunoaste
     * punctul zecimal si transforma 28.390934 in 28390934.
     */
    private fun num(value: Double, decimals: Int): String =
        "%.${decimals}f".format(Locale.US, value).replace('.', ',')

    fun formatDuration(ms: Long): String {
        val totalSeconds = ms / 1000
        return "%02d:%02d:%02d".format(totalSeconds / 3600, (totalSeconds / 60) % 60, totalSeconds % 60)
    }
}
