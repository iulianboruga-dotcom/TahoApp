package ro.upt.tahoapp.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ro.upt.tahoapp.data.local.EventEntity
import ro.upt.tahoapp.export.JournalCsv

/**
 * Verifica formatul de copie de siguranta a jurnalului.
 *
 * Proprietatea centrala este ca un eveniment scris si citit inapoi sa fie
 * identic cu originalul. Daca se pierde ceva la drum, copia de siguranta nu
 * este o copie, ci o aproximare — iar restaurarea din ea ar introduce date
 * false intr-un jurnal care pretinde ca nu se modifica niciodata.
 *
 * A doua proprietate: fisierele vechi, cu punct si virgula, raman citibile.
 */
class JournalCsvTest {

    private fun event(
        uuid: String = "11111111-2222-3333-4444-555555555555",
        payload: String = """{"status":"DRIVING"}"""
    ) = EventEntity(
        uuid = uuid,
        type = "STATUS_CHANGED",
        occurredAtUtc = 1_759_000_000_000L,
        recordedAtUtc = 1_759_000_000_123L,
        payloadJson = payload,
        deviceId = "telefon-test",
        correctsUuid = null,
        synced = false
    )

    @Test
    fun `un eveniment scris si citit inapoi ramane identic`() {
        val original = event()
        val citit = JournalCsv.parse(JournalCsv.row(original))

        assertNotNull(citit)
        assertEquals(original.uuid, citit!!.uuid)
        assertEquals(original.type, citit.type)
        assertEquals(original.occurredAtUtc, citit.occurredAtUtc)
        assertEquals(original.recordedAtUtc, citit.recordedAtUtc)
        assertEquals(original.payloadJson, citit.payloadJson)
        assertEquals(original.deviceId, citit.deviceId)
        assertEquals(original.correctsUuid, citit.correctsUuid)
    }

    @Test
    fun `payload-ul cu virgule si punct si virgula nu rupe coloanele`() {
        val original = event(payload = """{"a":1;"b":2,"c":"x;y,z"}""")
        val citit = JournalCsv.parse(JournalCsv.row(original))

        assertNotNull(citit)
        assertEquals(original.payloadJson, citit!!.payloadJson)
    }

    @Test
    fun `payload-ul cu ghilimele se pastreaza intact`() {
        val original = event(payload = """{"text":"a \"citat\" inauntru"}""")
        val citit = JournalCsv.parse(JournalCsv.row(original))

        assertNotNull(citit)
        assertEquals(original.payloadJson, citit!!.payloadJson)
    }

    @Test
    fun `un dispozitiv cu virgula in nume nu rupe coloanele`() {
        val original = event().copy(deviceId = "Samsung, A52")
        val citit = JournalCsv.parse(JournalCsv.row(original))

        assertEquals("Samsung, A52", citit?.deviceId)
    }

    @Test
    fun `legatura catre evenimentul corectat se pastreaza`() {
        val original = event().copy(
            type = "CORRECTION",
            correctsUuid = "99999999-8888-7777-6666-555555555555"
        )
        val citit = JournalCsv.parse(JournalCsv.row(original))

        assertEquals(original.correctsUuid, citit?.correctsUuid)
    }

    @Test
    fun `un eveniment importat nu se considera transmis`() {
        // Faptul ca a fost scris intr-un fisier nu inseamna ca a ajuns pe server.
        val original = event().copy(synced = true)
        val citit = JournalCsv.parse(JournalCsv.row(original))

        assertEquals(false, citit?.synced)
    }

    @Test
    fun `identitatea se pastreaza, deci reimportul nu poate dubla`() {
        // Constrangerea de unicitate din baza de date lucreaza pe uuid. Daca
        // acesta nu supravietuieste drumului prin fisier, idempotenta importului
        // dispare si o restaurare repetata ar dubla jurnalul.
        val original = event()
        val prima = JournalCsv.parse(JournalCsv.row(original))
        val aDoua = JournalCsv.parse(JournalCsv.row(original))

        assertEquals(original.uuid, prima?.uuid)
        assertEquals(prima?.uuid, aDoua?.uuid)
    }

    @Test
    fun `antetul propriu este recunoscut`() {
        assertTrue(JournalCsv.isJournalHeader(JournalCsv.HEADER))
        assertTrue(JournalCsv.isJournalHeader("﻿" + JournalCsv.HEADER))
        assertEquals(',', JournalCsv.separatorOf("﻿" + JournalCsv.HEADER))
    }

    @Test
    fun `antetul vechi cu punct si virgula este recunoscut`() {
        assertTrue(JournalCsv.isJournalHeader("﻿" + JournalCsv.LEGACY_HEADER))
        assertEquals(';', JournalCsv.separatorOf("﻿" + JournalCsv.LEGACY_HEADER))
    }

    @Test
    fun `un rand din formatul vechi se citeste corect`() {
        val vechi = "uuid-1;STATUS_CHANGED;1759000000000;1759000000123;telefon;;\"{\"\"status\"\":\"\"REST\"\"}\""
        val citit = JournalCsv.parse(vechi, ';')

        assertNotNull(citit)
        assertEquals("uuid-1", citit!!.uuid)
        assertEquals(1_759_000_000_000L, citit.occurredAtUtc)
        assertEquals("""{"status":"REST"}""", citit.payloadJson)
    }

    @Test
    fun `antetele de activitati, vechi si noi, nu sunt confundate`() {
        val vechi = "nr;stare;inceput;sfarsit;durata;durata_minute;distanta_km;viteza_max_kmh;puncte"
        val nou = "nr,stare,inceput,sfarsit,durata,durata_minute,distanta_km,viteza_max_kmh,puncte"
        assertTrue(!JournalCsv.isJournalHeader(vechi))
        assertTrue(!JournalCsv.isJournalHeader("﻿$vechi"))
        assertTrue(!JournalCsv.isJournalHeader(nou))
    }

    @Test
    fun `un rand cu numar gresit de coloane se respinge`() {
        assertNull(JournalCsv.parse("doar,trei,campuri"))
    }

    @Test
    fun `un rand cu moment nenumeric se respinge`() {
        val stricat = "uuid-1,STATUS_CHANGED,nu-e-numar,123,telefon,,\"{}\""
        assertNull(JournalCsv.parse(stricat))
    }

    @Test
    fun `un rand fara identificator se respinge`() {
        val fara = ",STATUS_CHANGED,100,200,telefon,,\"{}\""
        assertNull(JournalCsv.parse(fara))
    }

    @Test
    fun `un rand vechi citit cu separatorul nou se respinge, nu se ghiceste`() {
        val vechi = "uuid-1;STATUS_CHANGED;100;200;telefon;;\"{}\""
        assertNull(JournalCsv.parse(vechi, ','))
    }

    @Test
    fun `un fisier intreg se citeste, cu randurile stricate numarate`() {
        val e1 = event(uuid = "a")
        val e2 = event(uuid = "b")
        val lines = listOf("\uFEFF" + JournalCsv.HEADER, JournalCsv.row(e1), "stricat", "", JournalCsv.row(e2))
        val content = JournalCsv.parseFile(lines)

        assertNotNull(content)
        assertEquals(listOf("a", "b"), content!!.events.map { it.uuid })
        assertEquals(1, content.invalidRows)
    }

    @Test
    fun `un fisier vechi cu punct si virgula se citeste`() {
        val lines = listOf(
            JournalCsv.LEGACY_HEADER,
            "uuid-1;STATUS_CHANGED;100;200;telefon;;\"{}\""
        )
        assertEquals(1, JournalCsv.parseFile(lines)?.events?.size)
    }

    @Test
    fun `un fisier de activitati nu este luat drept jurnal`() {
        val lines = listOf("nr,stare,inceput,sfarsit,durata,durata_minute,distanta_km,viteza_max_kmh,puncte", "1,Condus,...")
        assertNull(JournalCsv.parseFile(lines))
    }
}
