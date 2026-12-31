package ro.upt.tahoapp.data.local

import android.content.Context
import android.content.SharedPreferences
import ro.upt.tahoapp.domain.gps.BatteryPolicy
import ro.upt.tahoapp.domain.gps.GpsMode
import ro.upt.tahoapp.domain.model.DriverStatus
import ro.upt.tahoapp.export.GpxFormat

/**
 * Preferinte locale.
 *
 * Nu contin date de evidenta — acelea stau exclusiv in jurnalul de evenimente.
 * Aici se pastreaza doar ce trebuie sa supravietuiasca intre porniri pentru
 * comoditatea utilizatorului: ce a completat ultima data si daca a trecut deja
 * prin intrebarea de la prima pornire.
 */
class AppPreferences(context: Context) {

    private val prefs = context.getSharedPreferences("tahoapp", Context.MODE_PRIVATE)

    /** Intrebarea despre orele anterioare a fost pusa cel putin o data (CF28). */
    var onboardingDone: Boolean
        get() = prefs.getBoolean(KEY_ONBOARDING, false)
        set(value) = prefs.edit().putBoolean(KEY_ONBOARDING, value).apply()

    /** Ultimul numar de inmatriculare folosit, precompletat la tura urmatoare. */
    var lastPlate: String
        get() = prefs.getString(KEY_PLATE, "") ?: ""
        set(value) = prefs.edit().putString(KEY_PLATE, value).apply()

    /** Ultimul kilometraj consemnat pe acest vehicul, pentru avertizarea din CF44. */
    var lastOdometer: Int
        get() = prefs.getInt(KEY_ODOMETER, 0)
        set(value) = prefs.edit().putInt(KEY_ODOMETER, value).apply()

    /**
     * Modul de utilizare (CF41).
     *
     * `true` — telefonul apartine soferului, deci vehiculul se cere la fiecare tura.
     * `false` — dispozitivul e montat in vehicul, deci soferul se cere la fiecare tura.
     */
    var personalDevice: Boolean
        get() = prefs.getBoolean(KEY_PERSONAL, true)
        set(value) = prefs.edit().putBoolean(KEY_PERSONAL, value).apply()

    /**
     * Utilizatorul a cerut monitorizarea si nu a oprit-o.
     *
     * Distinge oprirea voita de cea impusa de sistem. Mecanismul de supraveghere
     * reporneste serviciul numai in al doilea caz.
     */
    var trackingDesired: Boolean
        get() = prefs.getBoolean(KEY_DESIRED, false)
        set(value) = prefs.edit().putBoolean(KEY_DESIRED, value).apply()

    var driverName: String
        get() = prefs.getString(KEY_DRIVER, "") ?: ""
        set(value) = prefs.edit().putString(KEY_DRIVER, value).apply()

    // ------------------------------------------------------------------ GPS

    /** Modul ales de sofer. Se schimba numai manual. */
    var gpsMode: GpsMode
        get() = GpsMode.fromName(prefs.getString(KEY_GPS_MODE, null))
        set(value) = prefs.edit().putString(KEY_GPS_MODE, value.name).apply()

    /**
     * Intervalul unui mod, in milisecunde. Numai Custom se alege din setari;
     * celelalte moduri au intervalul lor fix.
     */
    fun intervalMs(mode: GpsMode): Long =
        if (mode != GpsMode.CUSTOM) mode.defaultIntervalMs
        else GpsMode.clampInterval(prefs.getLong(KEY_INTERVAL_PREFIX + mode.name, mode.defaultIntervalMs))

    fun setIntervalMs(mode: GpsMode, ms: Long) {
        prefs.edit().putLong(KEY_INTERVAL_PREFIX + mode.name, GpsMode.clampInterval(ms)).apply()
    }

    /** Sub acest nivel, cu telefonul neconectat, se trece pe Night. */
    var batteryThresholdPct: Int
        get() = prefs.getInt(KEY_BATTERY_THRESHOLD, BatteryPolicy.DEFAULT_THRESHOLD_PCT)
        set(value) = prefs.edit().putInt(KEY_BATTERY_THRESHOLD, value.coerceIn(5, 90)).apply()

    /** Starea de baterie descarcata, pastrata peste repornirile serviciului. */
    var batteryLowLatched: Boolean
        get() = prefs.getBoolean(KEY_BATTERY_LATCHED, false)
        set(value) = prefs.edit().putBoolean(KEY_BATTERY_LATCHED, value).apply()

    /**
     * Ultimul semn de viata al serviciului, in milisecunde UTC; 0 daca nu exista.
     *
     * La repornire, diferenta fata de acest moment spune daca a fost o pauza
     * scurta — se continua — sau o intrerupere, care inchide tura.
     */
    var serviceHeartbeat: Long
        get() = prefs.getLong(KEY_HEARTBEAT, 0)
        set(value) = prefs.edit().putLong(KEY_HEARTBEAT, value).apply()

    // ------------------------------------------------------------- senzori

    /** Colectarea accelerometrului — agregate pe secunda, docs/11. */
    var sensorAccel: Boolean
        get() = prefs.getBoolean(KEY_SENSOR_ACCEL, false)
        set(value) = prefs.edit().putBoolean(KEY_SENSOR_ACCEL, value).apply()

    /** Colectarea giroscopului. */
    var sensorGyro: Boolean
        get() = prefs.getBoolean(KEY_SENSOR_GYRO, false)
        set(value) = prefs.edit().putBoolean(KEY_SENSOR_GYRO, value).apply()

    /** Motocicletele, in ordinea butoanelor din notificare: numele (ex. „600”) si matricula. */
    var moto1Name: String
        get() = prefs.getString(KEY_MOTO1_NAME, "600") ?: "600"
        set(value) = prefs.edit().putString(KEY_MOTO1_NAME, value.trim()).apply()
    var moto1Plate: String
        get() = prefs.getString(KEY_MOTO1_PLATE, "") ?: ""
        set(value) = prefs.edit().putString(KEY_MOTO1_PLATE, value.trim().uppercase()).apply()
    var moto2Name: String
        get() = prefs.getString(KEY_MOTO2_NAME, "125") ?: "125"
        set(value) = prefs.edit().putString(KEY_MOTO2_NAME, value.trim()).apply()
    var moto2Plate: String
        get() = prefs.getString(KEY_MOTO2_PLATE, "") ?: ""
        set(value) = prefs.edit().putString(KEY_MOTO2_PLATE, value.trim().uppercase()).apply()

    /** Camionul 1 si masina 1: nume si matricula (vezi [motoNames] pentru motociclete). */
    var truck1Name: String
        get() = prefs.getString(KEY_TRUCK1_NAME, "") ?: ""
        set(value) = prefs.edit().putString(KEY_TRUCK1_NAME, value.trim()).apply()
    var truck1Plate: String
        get() = prefs.getString(KEY_TRUCK1_PLATE, null) ?: lastPlate
        set(value) = prefs.edit().putString(KEY_TRUCK1_PLATE, value.trim().uppercase()).apply()
    var car1Name: String
        get() = prefs.getString(KEY_CAR1_NAME, "") ?: ""
        set(value) = prefs.edit().putString(KEY_CAR1_NAME, value.trim()).apply()
    var car1Plate: String
        get() = prefs.getString(KEY_CAR1_PLATE, "") ?: ""
        set(value) = prefs.edit().putString(KEY_CAR1_PLATE, value.trim().uppercase()).apply()

    /**
     * Starea in care se trece cand nu se mai detecteaza mers. Implicit
     * disponibilitate; se poate alege pauza sau alta munca.
     */
    var afterDrivingStatus: DriverStatus
        get() = prefs.getString(KEY_AFTER_DRIVING, null)
            ?.let { n -> DriverStatus.entries.firstOrNull { it.name == n } }
            ?.takeIf { it != DriverStatus.DRIVING } ?: DriverStatus.AVAILABILITY
        set(value) = prefs.edit().putString(KEY_AFTER_DRIVING, value.name).apply()

    /** Numele motocicletelor definite (cele cu nume necompletat lipsesc). */
    val motoNames: List<String> get() = listOf(moto1Name, moto2Name).filter { it.isNotBlank() }

    /** Modul 0–100 permanent: serviciul salveaza fiecare accelerare si franare. */
    var sprintAuto: Boolean
        get() = prefs.getBoolean(KEY_SPRINT_AUTO, false)
        set(value) = prefs.edit().putBoolean(KEY_SPRINT_AUTO, value).apply()

    /** Ultima intrebare „ai ajuns la camion?”, ca sa nu se repete la fiecare intrare in parcare. */
    var lastTruckPromptUtc: Long
        get() = prefs.getLong(KEY_TRUCK_PROMPT, 0L)
        set(value) = prefs.edit().putLong(KEY_TRUCK_PROMPT, value).apply()

    /** Intervalul dintre doua puncte in fisierele GPX, in secunde. */
    var gpxIntervalS: Int
        get() = prefs.getInt(KEY_GPX_INTERVAL, GpxFormat.DEFAULT_INTERVAL_S)
        set(value) = prefs.edit().putInt(KEY_GPX_INTERVAL, GpxFormat.clampInterval(value)).apply()

    /**
     * Anunta orice schimbare a setarilor GPS sau de senzori. Apelantul pastreaza referinta
     * intoarsa: SharedPreferences tine ascultatorii doar prin referinte slabe.
     */
    fun onGpsSettingsChanged(callback: () -> Unit): SharedPreferences.OnSharedPreferenceChangeListener {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == KEY_GPS_MODE || key == KEY_BATTERY_THRESHOLD ||
                key == KEY_SENSOR_ACCEL || key == KEY_SENSOR_GYRO ||
                key == KEY_SPRINT_AUTO || key == KEY_AFTER_DRIVING ||
                key?.startsWith(KEY_INTERVAL_PREFIX) == true
            ) callback()
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        return listener
    }

    fun removeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        prefs.unregisterOnSharedPreferenceChangeListener(listener)
    }

    private companion object {
        const val KEY_ONBOARDING = "onboardingDone"
        const val KEY_PLATE = "lastPlate"
        const val KEY_ODOMETER = "lastOdometer"
        const val KEY_PERSONAL = "personalDevice"
        const val KEY_DRIVER = "driverName"
        const val KEY_DESIRED = "trackingDesired"
        const val KEY_GPS_MODE = "gpsMode"
        const val KEY_INTERVAL_PREFIX = "gpsInterval_"
        const val KEY_BATTERY_THRESHOLD = "batteryThresholdPct"
        const val KEY_BATTERY_LATCHED = "batteryLowLatched"
        const val KEY_HEARTBEAT = "serviceHeartbeat"
        const val KEY_SENSOR_ACCEL = "sensorAccel"
        const val KEY_SENSOR_GYRO = "sensorGyro"
        const val KEY_GPX_INTERVAL = "gpxIntervalS"
        const val KEY_MOTO1_NAME = "moto1Name"
        const val KEY_MOTO1_PLATE = "moto1Plate"
        const val KEY_MOTO2_NAME = "moto2Name"
        const val KEY_MOTO2_PLATE = "moto2Plate"
        const val KEY_SPRINT_AUTO = "sprintAuto"
        const val KEY_TRUCK1_NAME = "truck1Name"
        const val KEY_TRUCK1_PLATE = "truck1Plate"
        const val KEY_CAR1_NAME = "car1Name"
        const val KEY_CAR1_PLATE = "car1Plate"
        const val KEY_AFTER_DRIVING = "afterDrivingStatus"
        const val KEY_TRUCK_PROMPT = "lastTruckPromptUtc"
    }
}
