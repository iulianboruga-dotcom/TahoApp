package ro.upt.tahoapp.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/**
 * Accesul la jurnal.
 *
 * Nu exista metode de modificare a continutului si nu exista stergere.
 * Aceasta nu e o omisiune, ci decizia DA-7 exprimata in cod.
 */
@Dao
interface EventDao {

    /**
     * Inserarea ignora conflictele pe [EventEntity.uuid]: un eveniment deja
     * prezent nu se dubleaza si nu produce eroare. Retrimiterea aceluiasi
     * eveniment devine astfel inofensiva.
     */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(event: EventEntity): Long

    @Query("SELECT * FROM events WHERE occurredAtUtc >= :fromUtc ORDER BY occurredAtUtc ASC")
    fun observeSince(fromUtc: Long): Flow<List<EventEntity>>

    @Query("SELECT * FROM events WHERE occurredAtUtc >= :fromUtc ORDER BY occurredAtUtc ASC")
    suspend fun since(fromUtc: Long): List<EventEntity>

    @Query("SELECT * FROM events WHERE type = 'STATUS_CHANGED' ORDER BY occurredAtUtc DESC LIMIT 1")
    suspend fun lastStatusEvent(): EventEntity?

    /**
     * Jurnalul integral, pentru export si copie de siguranta.
     *
     * [since] returneaza doar fereastra de care are nevoie motorul de reguli —
     * potrivit pentru calcul, gresit pentru salvare. O copie de siguranta care
     * pastreaza numai ultimele trei saptamani nu este o copie de siguranta.
     */
    @Query("SELECT * FROM events ORDER BY occurredAtUtc ASC")
    suspend fun getAll(): List<EventEntity>

    /** Evenimentele dintr-un interval semideschis, pentru exportul pe saptamani. */
    @Query("SELECT * FROM events WHERE occurredAtUtc >= :fromUtc AND occurredAtUtc < :toUtc ORDER BY occurredAtUtc ASC")
    suspend fun between(fromUtc: Long, toUtc: Long): List<EventEntity>

    /** Momentul celui mai vechi eveniment, pentru a sti de unde incepe exportul. */
    @Query("SELECT MIN(occurredAtUtc) FROM events")
    suspend fun earliestOccurredAt(): Long?

    @Query("SELECT * FROM events WHERE synced = 0 ORDER BY occurredAtUtc ASC LIMIT :limit")
    suspend fun unsynced(limit: Int): List<EventEntity>

    /** Singura actualizare permisa: evidenta transmiterii, nu continutul faptului. */
    @Query("UPDATE events SET synced = 1 WHERE uuid IN (:uuids)")
    suspend fun markSynced(uuids: List<String>)

    @Query("SELECT COUNT(*) FROM events")
    fun observeCount(): Flow<Int>
}
