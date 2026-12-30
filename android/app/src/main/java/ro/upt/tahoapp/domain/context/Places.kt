package ro.upt.tahoapp.domain.context

import kotlin.math.cos
import kotlin.math.hypot

/**
 * Un loc salvat, vazut din logica de context: acasa, parcarea camionului,
 * depozite. Clasa nu depinde de Android (entitatea Room este `data.Place`).
 */
data class PlaceRef(val name: String, val kind: String, val lat: Double, val lon: Double)

/** Tipurile de loc. Se salveaza ca text; tipurile vechi raman valabile. */
object PlaceKinds {
    const val HOME = "ACASA"
    const val TRUCK_PARKING = "PARCARE"
    const val DEPOT = "DEPOZIT"
    const val OTHER = "ALTUL"

    val ALL = listOf(HOME, TRUCK_PARKING, DEPOT, OTHER)

    fun label(kind: String): String = when (kind) {
        HOME -> "Acasa"
        TRUCK_PARKING -> "Parcare camion"
        DEPOT -> "Depozit"
        else -> "Altul"
    }
}

object PlaceMatcher {

    /**
     * Raza in care o pozitie e considerata „la locul salvat”. 150 m acopera
     * eroarea GPS in cladiri si curtea unui depozit, fara sa prinda strada vecina.
     */
    const val RADIUS_M = 150.0

    private const val METERS_PER_DEGREE = 111_320.0

    fun distanceM(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val y = (lat2 - lat1) * METERS_PER_DEGREE
        val x = (lon2 - lon1) * METERS_PER_DEGREE * cos(Math.toRadians((lat1 + lat2) / 2))
        return hypot(x, y)
    }

    /** Cel mai apropiat loc in raza, sau null. */
    fun nearest(lat: Double, lon: Double, places: List<PlaceRef>, radiusM: Double = RADIUS_M): PlaceRef? =
        places.map { it to distanceM(lat, lon, it.lat, it.lon) }
            .filter { it.second <= radiusM }
            .minByOrNull { it.second }
            ?.first

    fun isAt(kind: String, lat: Double, lon: Double, places: List<PlaceRef>, radiusM: Double = RADIUS_M): Boolean =
        places.any { it.kind == kind && distanceM(lat, lon, it.lat, it.lon) <= radiusM }
}
