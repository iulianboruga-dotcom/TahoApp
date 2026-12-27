package ro.upt.tahoapp.data

import android.content.Context
import ro.upt.tahoapp.export.CsvExporter
import ro.upt.tahoapp.export.CsvFormat
import ro.upt.tahoapp.export.SprintCsv
import java.io.File
import java.time.ZoneId

/**
 * Istoricul curselor din ecranul Sprint, intr-un CSV din folderul intern al
 * aplicatiei. Nu sta in baza de date: nu are legatura cu jurnalul tahografului,
 * iar un fisier simplu se poate exporta asa cum e.
 */
class SprintStore(context: Context) {

    private val app = context.applicationContext
    private val file = File(app.filesDir, "sprint.csv")

    /** Cursele salvate, cele mai noi primele. */
    @Synchronized
    fun load(): List<SprintCsv.Record> =
        if (!file.exists()) emptyList()
        else SprintCsv.parse(file.readLines(Charsets.UTF_8)).sortedByDescending { it.result.startMillis }

    @Synchronized
    fun add(record: SprintCsv.Record) {
        if (!file.exists() || file.length() == 0L) file.writeText(SprintCsv.HEADER + "\n", Charsets.UTF_8)
        file.appendText(SprintCsv.row(record, ZoneId.systemDefault()) + "\n", Charsets.UTF_8)
    }

    @Synchronized
    fun remove(startMillis: Long) {
        val keep = load().filter { it.result.startMillis != startMillis }
        rewrite(file, keep, bom = false)
    }

    /** Copie in `Descarcari/TahoApp/TahoApp-sprint.csv`. */
    @Synchronized
    fun export(): CsvExporter.ExportResult {
        val out = File(CsvExporter.exportDir(app), "TahoApp-sprint.csv")
        rewrite(out, load().reversed(), bom = true)
        val uri = CsvExporter.publishToDownloads(app, out)
        return CsvExporter.ExportResult(out.name, out, uri)
    }

    private fun rewrite(target: File, records: List<SprintCsv.Record>, bom: Boolean) {
        val zone = ZoneId.systemDefault()
        target.bufferedWriter(Charsets.UTF_8).use { w ->
            if (bom) w.write(CsvFormat.BOM)
            w.write(SprintCsv.HEADER); w.write("\n")
            records.forEach { w.write(SprintCsv.row(it, zone)); w.write("\n") }
        }
    }
}
