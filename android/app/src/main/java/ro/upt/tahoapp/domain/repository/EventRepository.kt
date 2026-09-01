package ro.upt.tahoapp.domain.repository

import kotlinx.coroutines.flow.Flow
import ro.upt.tahoapp.domain.model.Event
import java.time.Instant

/**
 * Jurnalul de evenimente.
 *
 * Nu exista `update` si nu exista `delete`. Aceasta nu e o omisiune, ci
 * decizia DA-7 exprimata in cod: aplicatia mobila poate doar adauga.
 * Singura modificare permisa este marcarea sincronizarii, care nu atinge
 * continutul evenimentului.
 */
interface EventRepository {

    suspend fun append(event: Event)

    fun observeSince(moment: Instant): Flow<List<Event>>

    suspend fun since(moment: Instant): List<Event>

    suspend fun lastStatusEvent(): Event?

    suspend fun unsynced(limit: Int): List<Event>

    suspend fun markSynced(uuids: List<String>)
}
