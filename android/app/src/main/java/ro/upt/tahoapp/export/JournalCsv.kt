package ro.upt.tahoapp.export

import ro.upt.tahoapp.data.local.EventEntity

/**
 * Formatul de fisier al jurnalului de evenimente.
 *
 * ## De ce exista separat de exportul de activitati
 *
 * Fisierul de activitati contine *proiectia*: perioade de condus si de repaus
 * calculate din jurnal. Este lizibil si potrivit pentru raportare, dar nu poate
 * fi restaurat. Din doua motive.
 *
 * Primul: proiectia pierde informatie. Nu contine identificatorii evenimentelor,
 * nici momentul inregistrarii, nici dispozitivul, nici legatura dintre o
 * corectie si faptul corectat.
 *
 * Al doilea, mai grav: importul unei proiectii **nu poate fi idempotent**. Doua
 * randuri de perioade identice nu se pot deosebi unul de celalalt, deci
 * reimportarea aceluiasi fisier ar dubla continutul.
 *
 * Fisierul de fata contine jurnalul brut, cu [EventEntity.uuid] inclus. Cum
 * tabelul are constrangere de unicitate pe acea coloana si inserarea ignora
 * conflictele, reimportarea aceluiasi fisier de oricate ori nu schimba nimic.
 * Este acelasi mecanism prevazut in documentul 07 pentru sincronizarea cu
 * serverul, folosit aici local.
 *
 * ## Separatorul
 *
 * Fisierele noi folosesc virgula, ca toate exporturile — vezi [CsvFormat].
 * Fisierele scrise pana la versiunea 0.3 foloseau punct si virgula. Citirea
 * recunoaste separatorul dupa antet, deci ambele se pot reimporta.
 *
 * Momentele raman in milisecunde UTC: fisierul e o copie de siguranta citita de
 * aplicatie, nu un raport, iar un numar intreg nu poate fi interpretat gresit.
 *
 * ## Despre coloana payload
 *
 * Continutul JSON al unui eveniment contine el insusi virgule si ghilimele,
 * deci se incadreaza intre ghilimele duble, iar ghilimelele dinauntru se
 * dubleaza — conventia CSV obisnuita, pe care Excel o intelege.
 */
object JournalCsv {

    const val HEADER = "uuid,tip,petrecut_la,inregistrat_la,dispozitiv,corecteaza,continut"

    /** Antetul formatului vechi, cu punct si virgula. */
    const val LEGACY_HEADER = "uuid;tip;petrecut_la;inregistrat_la;dispozitiv;corecteaza;continut"

    /** Numarul de coloane. Un rand cu alt numar este respins, nu ghicit. */
    private const val COLUMNS = 7

    // ------------------------------------------------------------------ scriere

    fun row(event: EventEntity): String = listOf(
        field(event.uuid),
        field(event.type),
        event.occurredAtUtc.toString(),
        event.recordedAtUtc.toString(),
        field(event.deviceId),
        field(event.correctsUuid ?: ""),
        quote(event.payloadJson)
    ).joinToString(CsvFormat.SEP)

    // ------------------------------------------------------------------ citire

    /**
     * Recunoaste antetul acestui format, in oricare dintre cele doua variante.
     *
     * Detectarea se face dupa continut, nu dupa numele fisierului: un fisier
     * redenumit de utilizator trebuie sa fie in continuare citit corect.
     */
    fun isJournalHeader(line: String): Boolean {
        val l = clean(line)
        return l.startsWith("uuid,") || l.startsWith("uuid;")
    }

    /** Separatorul folosit de fisier, dedus din antet. */
    fun separatorOf(header: String): Char =
        if (clean(header).startsWith("uuid;")) ';' else ','

    /**
     * Transforma un rand in eveniment, sau intoarce null daca randul nu e valid.
     *
     * Un rand invalid se ignora, nu opreste importul. Un fisier partial corupt
     * trebuie sa-si predea partea buna: alternativa — respingerea intregului
     * fisier — ar pierde date recuperabile.
     *
     * Campul [EventEntity.synced] ramane fals: faptul ca un eveniment a fost
     * exportat intr-un fisier nu inseamna ca a ajuns pe server.
     */
    fun parse(line: String, separator: Char = ','): EventEntity? {
        val fields = split(line, separator)
        if (fields.size != COLUMNS) return null

        val uuid = fields[0].trim()
        val type = fields[1].trim()
        val occurredAt = fields[2].trim().toLongOrNull() ?: return null
        val recordedAt = fields[3].trim().toLongOrNull() ?: return null

        if (uuid.isEmpty() || type.isEmpty()) return null

        return EventEntity(
            uuid = uuid,
            type = type,
            occurredAtUtc = occurredAt,
            recordedAtUtc = recordedAt,
            payloadJson = fields[6],
            deviceId = fields[4].trim(),
            correctsUuid = fields[5].trim().ifEmpty { null },
            synced = false
        )
    }

    /** Rezultatul citirii unui fisier intreg. */
    data class FileContent(val events: List<EventEntity>, val invalidRows: Int)

    /**
     * Citeste un fisier intreg de jurnal, in oricare dintre formate.
     *
     * @return null daca prima linie nu este antetul unui jurnal — de exemplu,
     *   un fisier de activitati sau de pozitii ales din greseala
     */
    fun parseFile(lines: List<String>): FileContent? {
        val header = lines.firstOrNull() ?: return null
        if (!isJournalHeader(header)) return null
        val sep = separatorOf(header)

        var invalid = 0
        val events = lines.drop(1).filter { it.isNotBlank() }.mapNotNull { line ->
            parse(line, sep) ?: run { invalid++; null }
        }
        return FileContent(events, invalid)
    }

    // ------------------------------------------------------------------ interne

    private fun clean(line: String) = line.removePrefix(CsvFormat.BOM).trim()

    private fun quote(value: String): String =
        "\"" + value.replace("\"", "\"\"") + "\""

    /** Un camp simplu se incadreaza in ghilimele numai daca e nevoie. */
    private fun field(value: String): String =
        if (value.contains(',') || value.contains(';') || value.contains('"')) quote(value) else value

    /**
     * Imparte un rand in campuri, respectand ghilimelele.
     *
     * Impartirea simpla dupa separator ar rupe continutul JSON, care contine el
     * insusi separatori.
     */
    private fun split(line: String, separator: Char): List<String> {
        val fields = mutableListOf<String>()
        val current = StringBuilder()
        var inQuotes = false
        var i = 0

        while (i < line.length) {
            val c = line[i]
            when {
                c == '"' && inQuotes && i + 1 < line.length && line[i + 1] == '"' -> {
                    current.append('"')
                    i++
                }
                c == '"' -> inQuotes = !inQuotes
                c == separator && !inQuotes -> {
                    fields.add(current.toString())
                    current.clear()
                }
                else -> current.append(c)
            }
            i++
        }
        fields.add(current.toString())
        return fields
    }
}
