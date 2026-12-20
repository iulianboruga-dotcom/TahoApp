package ro.upt.tahoapp.domain.gps

/**
 * Modurile de achizitie a pozitiei.
 *
 * Fiecare mod cere pozitii la un interval fix, indiferent de stare. Varianta
 * anterioara era adaptiva — 30 s in repaus, 10 s la condus — si a pierdut
 * tocmai inceputul perioadelor de condus: comparatia cu tahograful pe
 * 14.09-02.10.2026 a aratat ca, la pornirea camionului, aplicatia era inca in
 * ritmul rar, iar 14% din primele doua minute ale perioadelor nu aveau nicio
 * pozitie.
 *
 * Modul se schimba **numai manual**. Singura exceptie este bateria — vezi
 * [BatteryPolicy].
 *
 * Intervalele implicite se pot schimba din setari, pentru fiecare mod.
 */
enum class GpsMode(val label: String, val defaultIntervalMs: Long) {
    /** 1 Hz, ca o aplicatie de inregistrare a traseelor. Prinde aproape tot. */
    MAXIM("Maxim", 1_000),

    /** 0,5 Hz. */
    MODERAT("Moderat", 2_000),

    /** 0,2 Hz — pentru noapte sau baterie descarcata. */
    NIGHT("Night", 5_000),

    /** Ales de utilizator. */
    CUSTOM("Custom", 3_000);

    companion object {
        const val MIN_INTERVAL_MS = 1_000L
        const val MAX_INTERVAL_MS = 600_000L

        fun clampInterval(ms: Long): Long = ms.coerceIn(MIN_INTERVAL_MS, MAX_INTERVAL_MS)

        fun fromName(name: String?): GpsMode =
            entries.firstOrNull { it.name == name } ?: MAXIM
    }
}

/**
 * Comutarea automata la bateria descarcata.
 *
 * Sub prag, cu telefonul neconectat la incarcator, se trece pe [GpsMode.NIGHT].
 * Revenirea la modul ales se face abia cand bateria trece de prag plus
 * [HYSTERESIS_PCT] puncte, sau cand telefonul e pus la incarcat. Fara aceasta
 * diferenta, aplicatia ar comuta inainte si inapoi in jurul pragului, la
 * fiecare procent castigat sau pierdut.
 *
 * Daca modul ales cere oricum pozitii mai rar decat Night — un Custom de 30 s,
 * de exemplu — bateria nu il schimba: trecerea pe Night ar creste consumul.
 *
 * Clasa nu depinde de Android, deci poate fi testata unitar.
 */
object BatteryPolicy {

    const val DEFAULT_THRESHOLD_PCT = 40
    const val HYSTERESIS_PCT = 10

    data class Decision(
        /** Modul aplicat efectiv. */
        val effective: GpsMode,
        /** Starea de baterie descarcata, de pastrat pana la urmatoarea decizie. */
        val lowBatteryLatched: Boolean
    )

    /**
     * @param batteryPct nivelul bateriei, sau null daca nu se cunoaste inca
     * @param latched starea intoarsa de decizia precedenta
     * @param intervalOf intervalul configurat al fiecarui mod
     */
    fun decide(
        chosen: GpsMode,
        batteryPct: Int?,
        charging: Boolean,
        latched: Boolean,
        thresholdPct: Int,
        intervalOf: (GpsMode) -> Long
    ): Decision {
        val nowLatched = when {
            charging -> false
            batteryPct == null -> latched
            batteryPct < thresholdPct -> true
            latched && batteryPct >= thresholdPct + HYSTERESIS_PCT -> false
            else -> latched
        }

        val effective =
            if (nowLatched && intervalOf(chosen) < intervalOf(GpsMode.NIGHT)) GpsMode.NIGHT
            else chosen

        return Decision(effective, nowLatched)
    }
}
