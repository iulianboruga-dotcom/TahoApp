package ro.upt.tahoapp.domain.rules

import java.time.Duration
import java.time.Instant

/**
 * Datoria de repaus rezultata dintr-un repaus saptamanal redus.
 *
 * Art. 8 alin. (6) din Regulamentul 561/2006: orice reducere a repausului
 * saptamanal trebuie compensata printr-o perioada de repaus echivalenta,
 * luata **in bloc**, atasata unei perioade de repaus de cel putin noua ore,
 * inainte de sfarsitul celei de-a treia saptamani urmatoare.
 *
 * Exemplu: un repaus saptamanal de 24 de ore in loc de 45 lasa o datorie de
 * 21 de ore. Ea nu se poate achita in transe si nu poate sta singura: trebuie
 * lipita de un repaus de minimum 9 ore, deci soferul are nevoie de o perioada
 * neintrerupta de cel putin 30 de ore.
 */
data class WeeklyRestCompensation(

    /** Cand a inceput repausul saptamanal redus care a generat datoria. */
    val reducedRestStart: Instant,

    /** Cat a durat efectiv acel repaus. */
    val reducedRestDuration: Duration,

    /** Cat lipseste fata de repausul saptamanal normal de 45 de ore. */
    val deficit: Duration,

    /** Ultimul moment la care compensarea mai poate fi luata. */
    val deadline: Instant,

    /** Momentul in care datoria a fost achitata, daca s-a intamplat. */
    val compensatedAt: Instant? = null
) {
    val isCompensated: Boolean get() = compensatedAt != null

    /**
     * Durata neintrerupta de care are nevoie soferul pentru a achita datoria:
     * deficitul, plus repausul de cel putin 9 ore de care trebuie sa fie atasat.
     */
    val requiredRestBlock: Duration
        get() = deficit.plus(RegulationLimits.DAILY_REST_REDUCED)

    /** Cat timp a mai ramas pana la termen, raportat la momentul dat. */
    fun timeLeft(now: Instant): Duration = Duration.between(now, deadline)

    fun isOverdue(now: Instant): Boolean = !isCompensated && now.isAfter(deadline)
}
