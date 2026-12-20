package ro.upt.tahoapp.export

import android.content.Context
import android.net.Uri
import ro.upt.tahoapp.data.AppDatabase

/**
 * Restaurarea jurnalului din fisierele de copie de siguranta (F1.4).
 *
 * Importul este **idempotent**: fiecare eveniment poarta un identificator unic,
 * iar inserarea ignora identificatorii deja prezenti. Acelasi fisier se poate
 * importa de oricate ori fara sa dubleze nimic; doua fisiere suprapuse — doua
 * exporturi ale aceleiasi saptamani — la fel.
 *
 * Se accepta ambele formate: cel actual, cu virgula, si cel de pana la 0.3,
 * cu punct si virgula. Formatul se recunoaste dupa continut, nu dupa nume.
 *
 * Fisierele de activitati si de pozitii nu se pot importa: activitatile sunt o
 * proiectie, fara identificatori, deci importul lor ar dubla datele la fiecare
 * repetare.
 */
object JournalImporter {

    data class Summary(
        val files: Int,
        val added: Int,
        val alreadyPresent: Int,
        val invalidRows: Int,
        val rejectedFiles: List<String>
    )

    suspend fun import(context: Context, uris: List<Uri>): Summary {
        val dao = AppDatabase.get(context).eventDao()
        var added = 0
        var present = 0
        var invalid = 0
        var files = 0
        val rejected = mutableListOf<String>()

        for (uri in uris) {
            val name = uri.lastPathSegment ?: uri.toString()
            val lines = runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readLines() }
            }.getOrNull()

            val content = lines?.let { JournalCsv.parseFile(it) }
            if (content == null) {
                rejected += name.substringAfterLast('/')
                continue
            }

            files++
            invalid += content.invalidRows
            for (event in content.events) {
                if (dao.insert(event) == -1L) present++ else added++
            }
        }
        return Summary(files, added, present, invalid, rejected)
    }
}
