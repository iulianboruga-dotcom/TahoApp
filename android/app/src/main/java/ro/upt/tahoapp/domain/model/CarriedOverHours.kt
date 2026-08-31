package ro.upt.tahoapp.domain.model

import java.time.Duration

/**
 * Orele conduse inainte de instalarea aplicatiei, declarate manual de sofer
 * (CF28-CF32).
 *
 * Fara ele, contoarele saptamanal si bisaptamanal ar porni de la zero si ar
 * subevalua situatia reala exact in primele doua saptamani de utilizare, cand
 * soferul nu are inca motive sa se indoiasca de cifrele afisate.
 *
 * [declared] fals inseamna ca utilizatorul a refuzat introducerea; in acest caz
 * interfata trebuie sa marcheze limitele saptamanale ca orientative.
 */
data class CarriedOverHours(
    val currentWeek: Duration = Duration.ZERO,
    val previousWeek: Duration = Duration.ZERO,
    val declared: Boolean = false
) {
    companion object {
        /** Niciun istoric declarat. */
        val NONE = CarriedOverHours()
    }
}
