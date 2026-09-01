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

    @Query("SELECT * FROM events WHERE synced = 0 ORDER BY occurredAtUtc ASC LIMIT :limit")
    suspend fun unsynced(limit: Int): List<EventEntity>

    /** Singura actualizare permisa: evidenta transmiterii, nu continutul faptului. */
    @Query("UPDATE events SET synced = 1 WHERE uuid IN (:uuids)")
    suspend fun markSynced(uuids: List<String>)

    @Query("SELECT COUNT(*) FROM events")
    fun observeCount(): Flow<Int>
}
