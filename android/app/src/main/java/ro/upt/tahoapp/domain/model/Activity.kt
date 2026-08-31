package ro.upt.tahoapp.domain.model

import java.time.Duration
import java.time.Instant

/**
 * O perioada continua petrecuta intr-o singura stare.
 *
 * [end] nul inseamna perioada in desfasurare. Toate momentele sunt in UTC,
 * conform deciziei DA-6: un vehicul de transport international traverseaza
 * mai multe fusuri intr-o singura zi de condus.
 */
data class Activity(
    val uuid: String,
    val status: DriverStatus,
    val start: Instant,
    val end: Instant? = null
) {
    init {
        require(end == null || !end.isBefore(start)) {
            "Perioada $uuid se incheie inaintea inceputului"
        }
    }

    val isOpen: Boolean get() = end == null

    /** Durata perioadei; pentru cea in curs, pana la [now]. */
    fun duration(now: Instant): Duration = Duration.between(start, effectiveEnd(now))

    /**
     * Cat din aceasta perioada cade in intervalul [from, to).
     *
     * Necesara pentru ca o perioada poate traversa granita unei zile sau a unei
     * saptamani calendaristice. Un repaus care incepe duminica la 22:00 si se
     * incheie luni la 08:00 apartine partial ambelor saptamani, iar cele doua
     * contoare trebuie sa primeasca fiecare partea care ii revine.
     */
    fun durationWithin(from: Instant, to: Instant, now: Instant): Duration {
        val realEnd = effectiveEnd(now)
        val overlapStart = maxOf(start, from)
        val overlapEnd = minOf(realEnd, to)
        return if (overlapEnd.isAfter(overlapStart)) {
            Duration.between(overlapStart, overlapEnd)
        } else {
            Duration.ZERO
        }
    }

    fun overlaps(from: Instant, to: Instant, now: Instant): Boolean =
        start.isBefore(to) && effectiveEnd(now).isAfter(from)

    private fun effectiveEnd(now: Instant): Instant = end ?: now
}

/** Suma duratelor de conducere din interval. */
fun List<Activity>.drivingWithin(from: Instant, to: Instant, now: Instant): Duration =
    filter { it.status.isDriving }
        .fold(Duration.ZERO) { total, activity ->
            total + activity.durationWithin(from, to, now)
        }
