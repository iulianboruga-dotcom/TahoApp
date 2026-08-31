package ro.upt.tahoapp.domain.rules

import ro.upt.tahoapp.domain.model.Activity
import ro.upt.tahoapp.domain.model.CarriedOverHours
import ro.upt.tahoapp.domain.model.ComplianceState
import java.time.Instant

/**
 * Interfata prin care restul aplicatiei ajunge la regulile din regulament.
 *
 * Este declarata in stratul de domeniu, ca implementarea sa poata fi inlocuita
 * fara ca interfata sau serviciul de monitorizare sa afle.
 */
interface ComplianceCalculator {

    fun evaluate(
        activities: List<Activity>,
        carriedOver: CarriedOverHours,
        now: Instant
    ): ComplianceState
}
