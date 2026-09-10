package ro.upt.tahoapp.data.local

import android.content.Context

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

    private companion object {
        const val KEY_ONBOARDING = "onboardingDone"
        const val KEY_PLATE = "lastPlate"
        const val KEY_ODOMETER = "lastOdometer"
        const val KEY_PERSONAL = "personalDevice"
        const val KEY_DRIVER = "driverName"
        const val KEY_DESIRED = "trackingDesired"
    }
}
