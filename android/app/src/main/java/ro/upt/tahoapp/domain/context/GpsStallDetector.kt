package ro.upt.tahoapp.domain.context

/**
 * Receptorul GPS blocat: nicio pozitie precisa de [windowMs], desi o pozitie
 * aproximativa recenta (WiFi, retea mobila) e la peste [minTravelM] de ultima
 * pozitie precisa — telefonul s-a deplasat fara GPS.
 *
 * Asa au aratat golurile din 21, 23 si 24.12.2026 (docs/12 §4.2): pozitiile au
 * trecut brusc de la 2–3 m la 35–45 m, in mers, si nu si-au revenit ore intregi;
 * o repornire a telefonului a rezolvat. Deplasarea ceruta ([minTravelM]) deosebeste
 * blocajul de lipsa normala a semnalului in casa sau intr-un depozit.
 *
 * [check] intoarce adevarat o singura data pe episod; o pozitie precisa il incheie.
 */
class GpsStallDetector(
    private val windowMs: Long = WINDOW_MS,
    private val goodAccuracyM: Double = GOOD_ACCURACY_M,
    private val minTravelM: Double = MIN_TRAVEL_M
) {
    private data class Fix(val t: Long, val lat: Double, val lon: Double)

    private var lastGood: Fix? = null
    private var lastCoarse: Fix? = null
    private var fired = false

    /** Orice pozitie primita, inainte de orice filtru de precizie. */
    fun onFix(t: Long, lat: Double, lon: Double, accuracyM: Double) {
        if (accuracyM <= goodAccuracyM) {
            lastGood = Fix(t, lat, lon)
            lastCoarse = null
            fired = false
            return
        }
        if (accuracyM <= MAX_COARSE_ACCURACY_M) lastCoarse = Fix(t, lat, lon)
    }

    /** Adevarat o singura data, cand blocajul e sigur. */
    fun check(now: Long): Boolean {
        val good = lastGood ?: return false
        val c = lastCoarse ?: return false
        if (fired || now - good.t < windowMs || now - c.t > windowMs) return false
        // Pozitia aproximativa recenta e departe de ultima pozitie precisa: te-ai deplasat fara GPS.
        if (PlaceMatcher.distanceM(good.lat, good.lon, c.lat, c.lon) < minTravelM) return false
        fired = true
        return true
    }

    companion object {
        /**
         * 10 minute fara pozitie precisa. Reluat pe 21–24.12.2026, ar fi anuntat toate
         * cele trei episoade (21.12 16:57, 23.12 12:49, 24.12 12:40) si nicio data acasa.
         */
        const val WINDOW_MS = 10 * 60_000L
        const val GOOD_ACCURACY_M = 25.0
        /** 2 km fata de ultima pozitie precisa: in vehicul, nu prin casa. */
        const val MIN_TRAVEL_M = 2_000.0
        const val MAX_COARSE_ACCURACY_M = 1_000.0
    }
}
