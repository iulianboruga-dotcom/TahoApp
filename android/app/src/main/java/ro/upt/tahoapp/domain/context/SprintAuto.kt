package ro.upt.tahoapp.domain.context

import ro.upt.tahoapp.domain.sprint.SprintMode
import ro.upt.tahoapp.domain.sprint.SprintResult
import ro.upt.tahoapp.domain.sprint.SprintTimer

/**
 * Modul 0–100 permanent: un cronometru de acceleratie si unul de franare,
 * rearmate dupa fiecare masuratoare, alimentate din pozitiile serviciului.
 *
 * Se pastreaza doar masuratorile care spun ceva: o acceleratie care atinge cel
 * putin [MIN_ACCEL_KMH], o franare 100–0 completa. Saltul GPS, oprirea fara
 * franare, cursele prea scurte se arunca in tacere.
 */
class SprintAuto {

    private var accel = SprintTimer(SprintMode.ACCELERATION)
    private var brake = SprintTimer(SprintMode.BRAKING)

    /** O pozitie; intoarce masuratorile incheiate acum (de obicei niciuna). */
    fun onSpeed(t: Long, kmh: Double, accuracyM: Double): List<SprintResult> {
        val out = mutableListOf<SprintResult>()
        accel.onSpeed(t, kmh, accuracyM)
        when (val s = accel.state) {
            is SprintTimer.State.Finished -> {
                if (s.result.maxSpeedKmh >= MIN_ACCEL_KMH && s.result.timeTo(30) != null) out += s.result
                accel = SprintTimer(SprintMode.ACCELERATION).also { it.onSpeed(t, kmh, accuracyM) }
            }
            is SprintTimer.State.Failed -> accel = SprintTimer(SprintMode.ACCELERATION).also { it.onSpeed(t, kmh, accuracyM) }
            else -> Unit
        }
        brake.onSpeed(t, kmh, accuracyM)
        when (val s = brake.state) {
            is SprintTimer.State.Finished -> {
                out += s.result
                brake = SprintTimer(SprintMode.BRAKING)
            }
            is SprintTimer.State.Failed -> brake = SprintTimer(SprintMode.BRAKING)
            else -> Unit
        }
        return out
    }

    /** Uita cursele in desfasurare (de exemplu la sosirea acasa). */
    fun reset() {
        accel = SprintTimer(SprintMode.ACCELERATION)
        brake = SprintTimer(SprintMode.BRAKING)
    }

    companion object {
        /** O acceleratie care nu ajunge la 30 km/h nu e o masuratoare (manevre, trafic). */
        const val MIN_ACCEL_KMH = 30.0
    }
}
