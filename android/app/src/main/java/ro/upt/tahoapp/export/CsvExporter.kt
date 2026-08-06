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
                        "%.2f".format(Locale.US, s.distanceMeters / 1000.0),
                        "%.1f".format(Locale.US, s.maxSpeedKmh),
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
                        "%.6f".format(Locale.US, p.latitude),
                        "%.6f".format(Locale.US, p.longitude),
                        "%.1f".format(Locale.US, p.speedKmh),
                        "%.1f".format(Locale.US, p.accuracyMeters),
                        "%.1f".format(Locale.US, p.altitude),
                        "%.0f".format(Locale.US, p.bearing),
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

    fun formatDuration(ms: Long): String {
        val totalMinutes = ms / 60_000
        return "%02d:%02d".format(totalMinutes / 60, totalMinutes % 60)
    }
}
