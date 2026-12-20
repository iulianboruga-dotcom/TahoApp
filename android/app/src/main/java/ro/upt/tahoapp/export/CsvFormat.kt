package ro.upt.tahoapp.export

import ro.upt.tahoapp.domain.rules.CalendarWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Conventiile fisierelor CSV exportate.
 *
 * ## Formatul international
 *
 * Separator **virgula**, zecimale cu **punct**, codificare UTF-8 cu marcaj BOM.
 * Este formatul pe care il citeste corect Excel cu setari regionale englezesti,
 * Google Sheets, Python, R si practic orice alt program.
 *
 * Pana la versiunea 0.3 fisierele foloseau conventia romaneasca — punct si
 * virgula ca separator, virgula zecimala. Excel cu setari englezesti taia atunci
 * fiecare rand la virgula zecimala si amesteca coloanele. Importul accepta in
 * continuare ambele formate, ca fisierele vechi sa poata fi citite.
 *
 * ## Momentele de timp
 *
 * Fiecare moment se scrie ca ora locala **cu fusul orar explicit**:
 * `2026-09-22T12:00:06+01:00`. Ora locala fara fus a produs deja o confuzie
 * reala la compararea cu tahograful, care lucreaza in UTC. Cu fusul scris,
 * conversia in UTC este neambigua, inclusiv in noaptea schimbarii orei.
 *
 * ## Granularitatea fisierelor
 *
 * - Jurnalul si activitatile: **cate un fisier pe saptamana calendaristica**,
 *   unitatea de rationament a regulamentului. Saptamana se masoara in UTC.
 * - Pozitiile: **cate un fisier pe zi**, in ora locala. La o pozitie pe secunda
 *   o saptamana ar avea ~600.000 de randuri, un fisier greu de deschis.
 *
 * Numele sunt deterministe — tipul, granularitatea si data de inceput — deci
 * un export repetat suprascrie fisierul in loc sa adauge inca unul.
 *
 * Clasa nu depinde de Android, deci poate fi testata unitar.
 */
object CsvFormat {

    const val SEP = ","

    /** Excel recunoaste codificarea UTF-8 doar daca fisierul incepe cu acest marcaj. */
    const val BOM = "﻿"

    const val ACTIVITIES_HEADER =
        "nr,stare,inceput,sfarsit,durata,durata_minute,distanta_km,viteza_max_kmh,puncte"

    const val POINTS_HEADER =
        "id,timp,latitudine,longitudine,viteza_kmh,pas_m,precizie_m,altitudine_m,directie,mod_gps,baterie_pct"

    const val SENSORS_HEADER =
        "timp,acc_esantioane,ax_rms,ay_rms,az_rms,ax_var,ay_var,az_var,acc_mag_medie,acc_mag_min,acc_mag_max," +
            "giro_esantioane,gx_rms,gy_rms,gz_rms"

    /**
     * `xxx` scrie decalajul intotdeauna ca `+HH:MM`. Varianta `XXX` ar scrie `Z`
     * pentru decalaj zero — iarna, in Tenerife, adica jumatate din an.
     */
    private val TIMESTAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ssxxx")

    private val DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd")

    // ------------------------------------------------------------------ valori

    fun timestamp(moment: Instant, zone: ZoneId): String =
        TIMESTAMP.format(moment.atZone(zone))

    /** Numar cu punct zecimal, indiferent de limba telefonului. */
    fun num(value: Double, decimals: Int): String =
        String.format(Locale.US, "%.${decimals}f", value)

    /** Durata sub forma HH:MM:SS. */
    fun duration(ms: Long): String {
        val s = ms / 1000
        return String.format(Locale.US, "%02d:%02d:%02d", s / 3600, (s / 60) % 60, s % 60)
    }

    fun activityRow(
        nr: Int,
        status: String,
        start: Instant,
        end: Instant?,
        durationMs: Long,
        distanceMeters: Double,
        maxSpeedKmh: Double,
        points: Int,
        zone: ZoneId
    ): String = listOf(
        nr.toString(),
        status,
        timestamp(start, zone),
        end?.let { timestamp(it, zone) } ?: "in curs",
        duration(durationMs),
        (durationMs / 60_000).toString(),
        num(distanceMeters / 1000.0, 2),
        num(maxSpeedKmh, 1),
        points.toString()
    ).joinToString(SEP)

    fun pointRow(
        id: Long,
        timeUtc: Long,
        latitude: Double,
        longitude: Double,
        speedKmh: Double,
        stepMeters: Double,
        accuracyMeters: Float,
        altitude: Double,
        bearing: Float,
        gpsMode: String,
        batteryPct: Int,
        zone: ZoneId
    ): String = listOf(
        id.toString(),
        timestamp(Instant.ofEpochMilli(timeUtc), zone),
        num(latitude, 6),
        num(longitude, 6),
        num(speedKmh, 1),
        num(stepMeters, 1),
        num(accuracyMeters.toDouble(), 1),
        num(altitude, 1),
        num(bearing.toDouble(), 0),
        gpsMode,
        batteryPct.toString()
    ).joinToString(SEP)

    /**
     * Un rand de agregate de senzori. Valorile lipsa — senzor oprit — raman goale,
     * nu zero: zero ar fi o masuratoare, golul spune ca nu s-a masurat.
     */
    fun sensorRow(timeUtc: Long, accSamples: Int, acc: List<Double?>, gyroSamples: Int, gyro: List<Double?>, zone: ZoneId): String {
        fun v(x: Double?, d: Int) = x?.let { num(it, d) } ?: ""
        return (listOf(timestamp(Instant.ofEpochMilli(timeUtc), zone), accSamples.toString()) +
            acc.map { v(it, 4) } + listOf(gyroSamples.toString()) + gyro.map { v(it, 4) }).joinToString(SEP)
    }

    // ------------------------------------------------------------------ nume

    /** Ex. `TahoApp-jurnal-sapt-2026-09-28.csv`. Data este lunea, in UTC. */
    fun weekFileName(kind: String, week: CalendarWeek): String =
        "TahoApp-$kind-sapt-${DATE.format(week.start.atZone(ZoneOffset.UTC))}.csv"

    /** Ex. `TahoApp-pozitii-zi-2026-09-28.csv`. Data este cea locala. */
    fun dayFileName(kind: String, day: LocalDate): String =
        "TahoApp-$kind-zi-${DATE.format(day)}.csv"

    // ------------------------------------------------------------------ intervale

    /** O zi locala, ca interval semideschis de momente UTC. */
    data class Day(val date: LocalDate, val fromUtc: Long, val toUtc: Long)

    /**
     * Zilele locale care acopera intervalul dat, in ordine.
     *
     * Limitele se calculeaza prin fusul orar, nu adunand 24 de ore: in zilele
     * schimbarii orei o zi locala are 23 sau 25 de ore.
     */
    fun localDays(fromUtc: Long, toUtc: Long, zone: ZoneId): List<Day> {
        if (toUtc < fromUtc) return emptyList()
        val first = Instant.ofEpochMilli(fromUtc).atZone(zone).toLocalDate()
        val last = Instant.ofEpochMilli(toUtc).atZone(zone).toLocalDate()

        val days = mutableListOf<Day>()
        var d = first
        while (!d.isAfter(last)) {
            days += Day(
                d,
                d.atStartOfDay(zone).toInstant().toEpochMilli(),
                d.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
            )
            d = d.plusDays(1)
        }
        return days
    }

    /** Saptamanile calendaristice care acopera intervalul dat, in ordine. */
    fun weeks(from: Instant, to: Instant): List<CalendarWeek> {
        val result = mutableListOf<CalendarWeek>()
        var w = CalendarWeek.containing(from)
        while (!w.start.isAfter(to)) {
            result += w
            w = w.next()
        }
        return result
    }
}
