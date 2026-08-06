package ro.upt.tahoapp.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface SegmentDao {

    @Insert
    suspend fun insert(segment: Segment): Long

    @Update
    suspend fun update(segment: Segment)

    @Query("SELECT * FROM segments ORDER BY startUtc DESC")
    fun observeAll(): Flow<List<Segment>>

    @Query("SELECT * FROM segments ORDER BY startUtc DESC")
    suspend fun getAll(): List<Segment>

    @Query("SELECT * FROM segments WHERE endUtc IS NULL ORDER BY startUtc DESC LIMIT 1")
    suspend fun getOpenSegment(): Segment?

    @Query("SELECT * FROM segments WHERE endUtc IS NULL ORDER BY startUtc DESC LIMIT 1")
    fun observeOpenSegment(): Flow<Segment?>

    /**
     * Recalculeaza distanta, viteza maxima si numarul de puncte pentru un segment,
     * pornind de la punctele care ii sunt atribuite in acel moment.
     * Astfel statisticile sunt corecte chiar daca punctele au fost reatribuite.
     */
    @Query("""
        UPDATE segments SET
            distanceMeters = (SELECT COALESCE(SUM(stepMeters), 0) FROM location_points WHERE segmentId = :segmentId),
            maxSpeedKmh    = (SELECT COALESCE(MAX(speedKmh), 0)   FROM location_points WHERE segmentId = :segmentId),
            pointCount     = (SELECT COUNT(*)                     FROM location_points WHERE segmentId = :segmentId)
        WHERE id = :segmentId
    """)
    suspend fun recomputeStats(segmentId: Long)

    @Query("DELETE FROM segments")
    suspend fun deleteAll()
}

@Dao
interface LocationPointDao {

    @Insert
    suspend fun insert(point: LocationPoint): Long

    /** Muta pe noul segment punctele inregistrate in fereastra de confirmare a tranzitiei. */
    @Query("UPDATE location_points SET segmentId = :newSegmentId WHERE timeUtc >= :fromUtc AND segmentId = :oldSegmentId")
    suspend fun reassign(oldSegmentId: Long, newSegmentId: Long, fromUtc: Long)

    @Query("SELECT COUNT(*) FROM location_points")
    fun observeCount(): Flow<Int>

    @Query("SELECT * FROM location_points ORDER BY timeUtc ASC")
    suspend fun getAll(): List<LocationPoint>

    @Query("DELETE FROM location_points")
    suspend fun deleteAll()
}
