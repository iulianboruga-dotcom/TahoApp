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
 * ## Despre coloana payload
 *
 * Continutul JSON al unui eveniment contine el insusi separatori si ghilimele,
 * deci se incadreaza intre ghilimele duble, iar ghilimelele dinauntru se
 * dubleaza — conventia CSV obisnuita, pe care Excel o intelege.
 */
object JournalCsv {

    const val HEADER = "uuid;tip;petrecut_la;inregistrat_la;dispozitiv;corecteaza;continut"

    /** Numarul de coloane. Un rand cu alt numar este respins, nu ghicit. */
    private const val COLUMNS = 7

    // ------------------------------------------------------------------ scriere

    fun row(event: EventEntity): String = listOf(
        event.uuid,
        event.type,
        event.occurredAtUtc.toString(),
        event.recordedAtUtc.toString(),
        event.deviceId,
        event.correctsUuid ?: "",
        quote(event.payloadJson)
    ).joinToString(";")

    // ------------------------------------------------------------------ citire

    /**
     * Recunoaste antetul acestui format.
     *
     * Detectarea se face dupa continut, nu dupa numele fisierului: un fisier
     * redenumit de utilizator trebuie sa fie in continuare citit corect.
     */
    fun isJournalHeader(line: String): Boolean =
        line.removePrefix("﻿").trim().startsWith("uuid;")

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
    fun parse(line: String): EventEntity? {
        val fields = split(line)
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

    // ------------------------------------------------------------------ interne

    private fun quote(value: String): String =
        "\"" + value.replace("\"", "\"\"") + "\""

    /**
     * Imparte un rand in campuri, respectand ghilimelele.
     *
     * Impartirea simpla dupa `;` ar rupe continutul JSON, care contine el insusi
     * separatori.
     */
    private fun split(line: String): List<String> {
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
                c == ';' && !inQuotes -> {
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
