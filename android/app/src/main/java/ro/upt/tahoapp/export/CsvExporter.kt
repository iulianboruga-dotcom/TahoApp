package ro.upt.tahoapp.export

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import ro.upt.tahoapp.data.AppDatabase
import ro.upt.tahoapp.data.local.RoomEventRepository
import ro.upt.tahoapp.domain.model.DriverStatus
import ro.upt.tahoapp.domain.projection.ActivityProjector
import ro.upt.tahoapp.domain.rules.CalendarWeek
import java.io.File
import java.io.Writer
import java.time.Instant
import java.time.ZoneId

/**
 * Genereaza fisierele CSV cu istoricul inregistrat.
 *
 * Un singur export produce toate fisierele, organizate dupa tip si perioada:
 *
 * | Fisier | Granularitate | Continut |
 * |---|---|---|
 * | `TahoApp-jurnal-sapt-AAAA-LL-ZZ.csv` | saptamana (UTC) | jurnalul brut, reimportabil |
 * | `TahoApp-activitati-sapt-AAAA-LL-ZZ.csv` | saptamana (UTC) | perioadele, pentru citit |
 * | `TahoApp-pozitii-zi-AAAA-LL-ZZ.csv` | zi (ora locala) | pozitiile brute |
 * | `TahoApp-senzori-zi-AAAA-LL-ZZ.csv` | zi (ora locala) | agregatele de senzori, pe secunda |
 *
 * Separat, din Setari, se pot face inregistrari brute scurte la frecventa maxima
 * (`TahoApp-brut-<eticheta>-<moment>.csv`, vezi [RawRecordingFormat]); le scrie
 * `RawRecorder` si le copiaza in Descarcari prin [publishToDownloads].
 *
 * Formatul — separator, zecimale, momente de timp — este descris in [CsvFormat].
 *
 * Fisierele se salveaza in folderul public `Descarcari/TahoApp`, de unde pot fi
 * deschise cu Excel sau copiate pe calculator. O copie ramane in folderul
 * aplicatiei, pentru lista de fisiere generate si pentru trimitere.
 *
 * ## Suprascrierea
 *
 * Numele sunt deterministe, deci un export repetat trebuie sa **inlocuiasca**
 * fisierul existent. In Descarcari asta nu se intampla de la sine: MediaStore
 * adauga un sufix — `nume (1).csv` — daca numele exista deja. De aceea fisierul
 * existent se cauta intai si se rescrie pe loc.
 *
 * Limita: fisierele create de o instalare anterioara, stearsa intre timp, nu mai
 * apartin aplicatiei si nu pot fi gasite fara permisiuni suplimentare. In acel
 * caz apare totusi un duplicat cu sufix. Actualizarile obisnuite nu sunt afectate.
 *
 * ## Zilele incheiate
 *
 * Pozitiile unei zile incheiate nu se mai schimba. O zi mai veche decat ieri, al
 * carei fisier exista deja, nu se rescrie: la o pozitie pe secunda, rescrierea
 * a treizeci de zile ar insemna sute de megaocteti la fiecare apasare.
 * Jurnalul si activitatile se rescriu intotdeauna — sunt mici, iar un import
 * poate adauga evenimente si in saptamanile trecute.
 */
object CsvExporter {

    private const val SUBDIR = "TahoApp"

    /** Rezultatul scrierii unui fisier. */
    data class ExportResult(
        val fileName: String,
        val localFile: File,
        val downloadUri: Uri?
    ) {
        val savedToDownloads: Boolean get() = downloadUri != null
    }

    /** Rezultatul unui export complet. */
    data class ExportSummary(
        val written: List<ExportResult>,
        val skippedDays: Int
    ) {
        val allInDownloads: Boolean get() = written.all { it.savedToDownloads }
    }

    // ------------------------------------------------------------------ export

    suspend fun exportAll(context: Context): ExportSummary {
        val zone = ZoneId.systemDefault()
        val now = Instant.now()
        val written = mutableListOf<ExportResult>()

        written += exportJournal(context)
        written += exportActivities(context, zone, now)
        val (points, skipped) = exportPoints(context, zone, now)
        written += points
        val (sensors, skippedSensors) = exportSensors(context, zone, now)
        written += sensors

        return ExportSummary(written, skipped + skippedSensors)
    }

    /**
     * Jurnalul de evenimente, cate un fisier pe saptamana calendaristica.
     *
     * Aceasta este copia de siguranta reala a aplicatiei. Spre deosebire de
     * fisierul de activitati, continutul ei poate fi reimportat — vezi [JournalCsv].
     */
    private suspend fun exportJournal(context: Context): List<ExportResult> {
        val dao = AppDatabase.get(context).eventDao()
        val earliest = dao.earliestOccurredAt() ?: return emptyList()

        return CsvFormat.weeks(Instant.ofEpochMilli(earliest), Instant.now()).mapNotNull { week ->
            val events = dao.between(week.start.toEpochMilli(), week.end.toEpochMilli())
            if (events.isEmpty()) return@mapNotNull null
            write(context, CsvFormat.weekFileName("jurnal", week)) { w ->
                w.write(JournalCsv.HEADER); w.write("\n")
                events.forEach { w.write(JournalCsv.row(it)); w.write("\n") }
            }
        }
    }

    /**
     * Perioadele de activitate, cate un fisier pe saptamana.
     *
     * Perioadele sunt proiectia intregului jurnal. O perioada se trece in
     * saptamana in care a inceput — un repaus de duminica noaptea apare deci
     * in fisierul saptamanii care se incheie, cu sfarsitul real, de luni.
     *
     * Distanta si viteza maxima se obtin interogand pozitiile din intervalul
     * fiecarei perioade.
     */
    private suspend fun exportActivities(context: Context, zone: ZoneId, now: Instant): List<ExportResult> {
        val db = AppDatabase.get(context)
        val events = RoomEventRepository(db.eventDao()).since(Instant.EPOCH)
        if (events.isEmpty()) return emptyList()

        val byWeek = ActivityProjector.project(events, now)
            .sortedBy { it.start }
            .groupBy { CalendarWeek.containing(it.start) }

        val pointDao = db.locationPointDao()
        return byWeek.map { (week, activities) ->
            write(context, CsvFormat.weekFileName("activitati", week)) { w ->
                w.write(CsvFormat.ACTIVITIES_HEADER); w.write("\n")
                activities.forEachIndexed { i, a ->
                    val end = a.end ?: now
                    val stats = pointDao.statsBetween(a.start.toEpochMilli(), end.toEpochMilli())
                    w.write(
                        CsvFormat.activityRow(
                            nr = i + 1,
                            status = a.status.label(),
                            start = a.start,
                            end = a.end,
                            durationMs = a.duration(now).toMillis(),
                            distanceMeters = stats.distanceMeters,
                            maxSpeedKmh = stats.maxSpeedKmh,
                            points = stats.pointCount,
                            zone = zone
                        )
                    )
                    w.write("\n")
                }
            }
        }
    }

    /** Pozitiile brute, cate un fisier pe zi locala. Intoarce si numarul zilelor sarite. */
    private suspend fun exportPoints(
        context: Context,
        zone: ZoneId,
        now: Instant
    ): Pair<List<ExportResult>, Int> {
        val dao = AppDatabase.get(context).locationPointDao()
        val first = dao.earliestTime() ?: return emptyList<ExportResult>() to 0
        val last = dao.latestTime() ?: return emptyList<ExportResult>() to 0

        val yesterday = now.atZone(zone).toLocalDate().minusDays(1)
        val results = mutableListOf<ExportResult>()
        var skipped = 0

        for (day in CsvFormat.localDays(first, last, zone)) {
            val name = CsvFormat.dayFileName("pozitii", day.date)
            if (day.date.isBefore(yesterday) && File(exportDir(context), name).exists()) {
                skipped++
                continue
            }
            val points = dao.between(day.fromUtc, day.toUtc)
            if (points.isEmpty()) continue

            results += write(context, name) { w ->
                w.write(CsvFormat.POINTS_HEADER); w.write("\n")
                points.forEach { p ->
                    w.write(
                        CsvFormat.pointRow(
                            p.id, p.timeUtc, p.latitude, p.longitude, p.speedKmh,
                            p.stepMeters, p.accuracyMeters, p.altitude, p.bearing,
                            p.gpsMode, p.batteryPct, zone
                        )
                    )
                    w.write("\n")
                }
            }
        }
        return results to skipped
    }

    /** Agregatele de senzori, cate un fisier pe zi locala (~12 MB la colectare continua). */
    private suspend fun exportSensors(
        context: Context,
        zone: ZoneId,
        now: Instant
    ): Pair<List<ExportResult>, Int> {
        val dao = AppDatabase.get(context).sensorSecondDao()
        val first = dao.earliestTime() ?: return emptyList<ExportResult>() to 0
        val last = dao.latestTime() ?: return emptyList<ExportResult>() to 0

        val yesterday = now.atZone(zone).toLocalDate().minusDays(1)
        val results = mutableListOf<ExportResult>()
        var skipped = 0

        for (day in CsvFormat.localDays(first, last, zone)) {
            val name = CsvFormat.dayFileName("senzori", day.date)
            if (day.date.isBefore(yesterday) && File(exportDir(context), name).exists()) {
                skipped++
                continue
            }
            val rows = dao.between(day.fromUtc, day.toUtc)
            if (rows.isEmpty()) continue

            results += write(context, name) { w ->
                w.write(CsvFormat.SENSORS_HEADER); w.write("\n")
                rows.forEach { r ->
                    w.write(
                        CsvFormat.sensorRow(
                            r.timeUtc,
                            r.accSamples,
                            listOf(r.axRms, r.ayRms, r.azRms, r.axVar, r.ayVar, r.azVar, r.accMagMean, r.accMagMin, r.accMagMax),
                            r.gyroSamples,
                            listOf(r.gxRms, r.gyRms, r.gzRms),
                            zone
                        )
                    )
                    w.write("\n")
                }
            }
        }
        return results to skipped
    }

    private fun DriverStatus.label(): String = when (this) {
        DriverStatus.DRIVING -> "Condus"
        DriverStatus.WORK -> "Alta munca"
        DriverStatus.AVAILABILITY -> "Disponibil"
        DriverStatus.REST -> "Repaus"
    }

    // ----------------------------------------------------------------- scriere

    /**
     * Scrie fisierul local in flux, apoi il copiaza in Descarcari.
     *
     * Continutul nu se construieste in memorie: o zi de pozitii la 1 Hz are
     * aproximativ 8 MB.
     *
     * Functia este `inline` pentru ca blocul de scriere sa poata apela interogari
     * `suspend` — statisticile fiecarei perioade se citesc din baza de date.
     */
    private inline fun write(context: Context, fileName: String, body: (Writer) -> Unit): ExportResult {
        val local = File(exportDir(context), fileName)
        local.bufferedWriter(Charsets.UTF_8).use { w ->
            if (fileName.endsWith(".csv")) w.write(CsvFormat.BOM)
            body(w)
        }
        val uri = runCatching { saveToDownloads(context, local) }.getOrNull()
        return ExportResult(fileName, local, uri)
    }

    /**
     * Copiaza fisierul in `Descarcari/TahoApp`, inlocuindu-l pe cel cu acelasi nume.
     * Pe Android 10 si mai nou se foloseste MediaStore, care nu cere nicio permisiune.
     */
    private fun saveToDownloads(context: Context, source: File): Uri? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI
            val relativePath = "${Environment.DIRECTORY_DOWNLOADS}/$SUBDIR/"

            val existing = resolver.query(
                collection,
                arrayOf(MediaStore.Downloads._ID),
                "${MediaStore.Downloads.DISPLAY_NAME} = ? AND ${MediaStore.Downloads.RELATIVE_PATH} = ?",
                arrayOf(source.name, relativePath),
                null
            )?.use { c -> if (c.moveToFirst()) ContentUris.withAppendedId(collection, c.getLong(0)) else null }

            if (existing != null) {
                resolver.openOutputStream(existing, "wt")?.use { out ->
                    source.inputStream().use { it.copyTo(out) }
                }
                return existing
            }

            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, source.name)
                // Tipul trebuie sa corespunda extensiei: altfel Android adauga „.csv” la un KML.
                put(MediaStore.Downloads.MIME_TYPE, mimeOf(source.name))
                put(MediaStore.Downloads.RELATIVE_PATH, relativePath)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = resolver.insert(collection, values) ?: return null
            resolver.openOutputStream(uri)?.use { out -> source.inputStream().use { it.copyTo(out) } }
            resolver.update(uri, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null)
            return uri
        }

        @Suppress("DEPRECATION")
        val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), SUBDIR)
        if (!dir.exists()) dir.mkdirs()
        val target = File(dir, source.name)
        source.copyTo(target, overwrite = true)
        return Uri.fromFile(target)
    }

    /**
     * Copiaza in `Descarcari/TahoApp` un fisier scris deja in [exportDir] —
     * de exemplu o inregistrare bruta de senzori. Intoarce `null` daca nu s-a putut.
     */
    fun publishToDownloads(context: Context, file: File): Uri? =
        runCatching { saveToDownloads(context, file) }.getOrNull()

    /**
     * Traseele, cate un GPX pe zi locala, cu cel mult o pozitie la [intervalS]
     * secunde (vezi [GpxFormat]). Se rescriu toate zilele, pentru ca intervalul
     * se poate schimba de la un export la altul.
     */
    suspend fun exportGpx(context: Context, intervalS: Int): List<ExportResult> {
        val dao = AppDatabase.get(context).locationPointDao()
        val first = dao.earliestTime() ?: return emptyList()
        val last = dao.latestTime() ?: return emptyList()
        val zone = ZoneId.systemDefault()
        val results = mutableListOf<ExportResult>()
        for (day in CsvFormat.localDays(first, last, zone)) {
            val points = dao.between(day.fromUtc, day.toUtc).map {
                GpxFormat.Point(it.timeUtc, it.latitude, it.longitude, it.altitude, it.accuracyMeters.toDouble())
            }
            val segments = GpxFormat.segments(points, intervalS)
            if (segments.isEmpty()) continue
            results += write(context, GpxFormat.fileName(day.date)) { w ->
                w.write(GpxFormat.build("TahoApp ${day.date}", segments))
            }
        }
        return results
    }

    /** Locurile salvate, ca KML — se importa in Google My Maps sau Google Earth. */
    fun exportPlaces(context: Context, items: List<PlacesKml.Item>): ExportResult =
        write(context, "TahoApp-locuri.kml") { w -> w.write(PlacesKml.build(items)) }

    // ------------------------------------------------------------------ actiuni

    /** Deschide fisierul cu o aplicatie capabila sa citeasca CSV (Excel, Sheets, editor de text). */
    fun open(context: Context, file: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mimeOf(file.name))
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(Intent.createChooser(intent, "Deschide ${file.name}").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /** Trimite fisierul altei aplicatii. */
    fun share(context: Context, file: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mimeOf(file.name)
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, file.name)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(
            Intent.createChooser(intent, "Trimite ${file.name}").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

    // ------------------------------------------------------------------ ajutor

    private fun mimeOf(name: String) = when {
        name.endsWith(".kml") -> "application/vnd.google-earth.kml+xml"
        name.endsWith(".gpx") -> "application/gpx+xml"
        else -> "text/csv"
    }

    /** Folderul aplicatiei in care se pastreaza copiile locale ale fisierelor. */
    internal fun exportDir(context: Context): File =
        File(context.getExternalFilesDir(null), "export").apply { mkdirs() }

    /** Fisierele generate, cele mai recente primele. */
    fun existingFiles(context: Context): List<File> =
        exportDir(context).listFiles()
            ?.filter { f -> listOf("csv", "kml", "gpx").any { f.extension.equals(it, ignoreCase = true) } }
            ?.sortedByDescending { it.lastModified() }
            ?: emptyList()
}
