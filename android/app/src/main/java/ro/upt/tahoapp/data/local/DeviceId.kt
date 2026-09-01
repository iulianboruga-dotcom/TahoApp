package ro.upt.tahoapp.data.local

import android.content.Context
import java.util.UUID

/**
 * Identificatorul dispozitivului, generat o singura data si pastrat local.
 *
 * Insoteste fiecare eveniment, pentru ca la sincronizare sa se poata stabili
 * de pe ce telefon a venit. Este necesar cand acelasi sofer foloseste doua
 * dispozitive (CF47) si la identificarea suprapunerilor.
 *
 * Nu se foloseste identificatorul de sistem al telefonului: acela e o valoare
 * cu caracter personal, iar aici e nevoie doar de a deosebi doua aparate.
 */
object DeviceId {

    private const val PREFS = "tahoapp"
    private const val KEY = "deviceId"

    fun get(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs.getString(KEY, null)?.let { return it }

        val generated = UUID.randomUUID().toString()
        prefs.edit().putString(KEY, generated).apply()
        return generated
    }
}
