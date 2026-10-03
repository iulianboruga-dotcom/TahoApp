package ro.upt.tahoapp.export

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import ro.upt.tahoapp.data.AppDatabase
import ro.upt.tahoapp.domain.model.Activity
import ro.upt.tahoapp.domain.model.DriverStatus
import ro.upt.tahoapp.domain.rules.CalendarWeek
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Genereaza fisierele CSV cu istoricul inregistrat.
 *
 * Fisierul se salveaza direct in folderul public Descarcari, de unde poate fi
 * deschis cu Excel sau cu orice alta aplicatie, fara sa fie nevoie sa fie
 * trimis mai intai altcuiva. O copie ramane in folderul aplicatiei, pentru
 * lista de fisiere generate si pentru trimitere.
 */
object CsvExporter {

    /** Excel recunoaste codificarea UTF-8 doar daca fisierul incepe cu acest marcaj. */
    private const val BOM = "\uFEFF"

    private val TIMESTAMP = DateTimeFormatter
        .ofPattern("yyyy-MM-dd HH:mm:ss")
        .withZone(ZoneId.systemDefault())

    private val FILE_STAMP = DateTimeFormatter
        .ofPattern("yyyyMMdd-HHmmss")
        .withZone(ZoneId.systemDefault())

    /**
     * Eticheta saptamanii, in UTC.
     *
     * Granita saptamanii este definita in UTC de regulament; formatarea ei in
     * ora locala ar produce, in Tenerife, o eticheta cu o zi mai devreme.
     */
    private val WEEK_STAMP = DateTimeFormatter
        .ofPattern("yyyy-MM-dd")
        .withZone(ZoneOffset.UTC)

    /** Rezultatul unui export. */
    data class ExportResult(
        val fileName: String,
        val localFile: File,
        val downloadUri: Uri?
    ) {
        val savedToDownloads: Boolean get() = downloadUri != null
    }

    // ------------------------------------------------------------------ export

    /**
     * Exporta perioadele de activitate.
     *
     * Perioadele nu se mai citesc dintr-un tabel: sunt proiectia jurnalului de
     * evenimente, calculata inainte de apel. Distanta si viteza maxima se obtin
     * interogand pozitiile care cad in intervalul fiecarei perioade.
     */
    suspend fun exportActivities(context: Context, activities: List<Activity>): ExportResult {
        val dao = AppDatabase.get(context).locationPointDao()
        val now = Instant.now()

        val sb = StringBuilder(BOM)
        sb.append("nr;stare;inceput;sfarsit;durata;durata_minute;distanta_km;viteza_max_kmh;puncte\n")

        activities.sortedBy { it.start }.forEachIndexed { index, activity ->
            val end = activity.end ?: now
            val stats = dao.statsBetween(activity.start.toEpochMilli(), end.toEpochMilli())
            val durationMs = activity.duration(now).toMillis()

            sb.append(
                listOf(
                    index + 1,
                    activity.status.romanianLabel(),
                    TIMESTAMP.format(activity.start),
                    activity.end?.let { TIMESTAMP.format(it) } ?: "in curs",
                    formatDuration(durationMs),
                    durationMs / 60_000,
                    num(stats.distanceMeters / 1000.0, 2),
                    num(stats.maxSpeedKmh, 1),
                    stats.pointCount
                ).joinToString(";")
            ).append("\n")
        }

        return write(context, "TahoApp-activitati-${FILE_STAMP.format(Instant.now())}.csv", sb.toString())
    }

    private fun DriverStatus.romanianLabel(): String = when (this) {
        DriverStatus.DRIVING -> "Condus"
        DriverStatus.WORK -> "Alta munca"
        DriverStatus.AVAILABILITY -> "Disponibil"
        DriverStatus.REST -> "Repaus"
    }

    /**
     * Exporta jurnalul de evenimente, cate un fisier pe saptamana calendaristica.
     *
     * Aceasta este copia de siguranta reala a aplicatiei. Spre deosebire de
     * exportul de activitati, continutul ei poate fi reimportat — vezi [JournalCsv].
     *
     * ## De ce pe saptamani, si de ce cu nume determinist
     *
     * Saptamana calendaristica este unitatea de rationament a regulamentului, deci
     * un fisier corespunde exact unui interval in care contoarele au sens. Iar
     * numele fiind derivat din data de luni, acelasi interval produce intotdeauna
     * acelasi nume: un export repetat **suprascrie** fisierul, in loc sa adauge
     * inca unul cu continut suprapus. Exporturile cu marcaj de timp produceau
     * fisiere din care nu se mai putea spune care pe ce perioada se intinde.
     *
     * Saptamanile incheiate sunt finale si se rescriu identic. Numai cea curenta
     * isi mai schimba continutul.
     *
     * Se numeste dupa data de luni, nu dupa numarul ISO al saptamanii, pentru ca
     * numerotarea ISO are cazuri in care saptamana 1 a unui an incepe in decembrie
     * anul precedent — o sursa de confuzie inutila intr-un nume de fisier.
     */
    suspend fun exportJournal(context: Context): List<ExportResult> {
        val dao = AppDatabase.get(context).eventDao()
        val earliest = dao.earliestOccurredAt() ?: return emptyList()

        val results = mutableListOf<ExportResult>()
        var week = CalendarWeek.containing(Instant.ofEpochMilli(earliest))
        val now = Instant.now()

        while (week.start.isBefore(now)) {
            val events = dao.between(week.start.toEpochMilli(), week.end.toEpochMilli())
            if (events.isNotEmpty()) {
                val sb = StringBuilder(BOM).append(JournalCsv.HEADER).append("\n")
                events.forEach { sb.append(JournalCsv.row(it)).append("\n") }
                results += write(context, "TahoApp-${weekLabel(week)}-jurnal.csv", sb.toString())
            }
            week = week.next()
        }
        return results
    }

    /** Eticheta unei saptamani: data zilei de luni, in UTC. */
    private fun weekLabel(week: CalendarWeek): String = WEEK_STAMP.format(week.start)

    suspend fun exportPoints(context: Context): ExportResult {
        val points = AppDatabase.get(context).locationPointDao().getAll()

        val sb = StringBuilder(BOM)
        sb.append("id;timp;latitudine;longitudine;viteza_kmh;pas_m;precizie_m;altitudine_m;directie\n")
        points.forEach { p ->
            sb.append(
                listOf(
                    p.id,
                    TIMESTAMP.format(Instant.ofEpochMilli(p.timeUtc)),
                    num(p.latitude, 6),
                    num(p.longitude, 6),
                    num(p.speedKmh, 1),
                    num(p.stepMeters, 1),
                    num(p.accuracyMeters.toDouble(), 1),
                    num(p.altitude, 1),
                    num(p.bearing.toDouble(), 0)
                ).joinToString(";")
            ).append("\n")
        }

        return write(context, "TahoApp-pozitii-${FILE_STAMP.format(Instant.now())}.csv", sb.toString())
    }

    // ----------------------------------------------------------------- scriere

    private fun write(context: Context, fileName: String, content: String): ExportResult {
        val local = File(exportDir(context), fileName).apply { writeText(content) }
        val uri = runCatching { saveToDownloads(context, fileName, content) }.getOrNull()
        return ExportResult(fileName, local, uri)
    }

    /**
     * Scrie fisierul in folderul public Descarcari.
     * Pe Android 10 si mai nou se foloseste MediaStore, care nu cere nicio permisiune.
     */
    private fun saveToDownloads(context: Context, fileName: String, content: String): Uri? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                put(MediaStore.Downloads.MIME_TYPE, "text/csv")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return null
            resolver.openOutputStream(uri)?.use { it.write(content.toByteArray()) }
            resolver.update(uri, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null)
            return uri
        }

        @Suppress("DEPRECATION")
        val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        if (!dir.exists()) dir.mkdirs()
        val file = File(dir, fileName)
        file.writeText(content)
        return Uri.fromFile(file)
    }

    // ------------------------------------------------------------------ actiuni

    /** Deschide fisierul cu o aplicatie capabila sa citeasca CSV (Excel, Sheets, editor de text). */
    fun open(context: Context, file: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "text/csv")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(Intent.createChooser(intent, "Deschide ${file.name}").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /** Trimite fisierul altei aplicatii. */
    fun share(context: Context, file: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/csv"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, file.name)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(
            Intent.createChooser(intent, "Trimite ${file.name}").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

    // ------------------------------------------------------------------ ajutor

    private fun exportDir(context: Context): File =
        File(context.getExternalFilesDir(null), "export").apply { mkdirs() }

    fun existingFiles(context: Context): List<File> =
        exportDir(context).listFiles()
            ?.filter { it.extension.equals("csv", ignoreCase = true) }
            ?.sortedByDescending { it.lastModified() }
            ?: emptyList()

    /**
     * Numar cu virgula zecimala. Excel in setare romaneasca nu recunoaste
     * punctul zecimal si transforma 28.390934 in 28390934.
     */
    private fun num(value: Double, decimals: Int): String =
        "%.${decimals}f".format(Locale.US, value).replace('.', ',')

    /** Durata sub forma HH:MM:SS. */
    fun formatDuration(ms: Long): String {
        val totalSeconds = ms / 1000
        return "%02d:%02d:%02d".format(totalSeconds / 3600, (totalSeconds / 60) % 60, totalSeconds % 60)
    }
}
