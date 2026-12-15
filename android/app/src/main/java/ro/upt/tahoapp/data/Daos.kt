package ro.upt.tahoapp.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/** Rezultatul agregarii pozitiilor dintr-un interval. */
data class IntervalStats(
    val distanceMeters: Double,
    val maxSpeedKmh: Double,
    val pointCount: Int
)

@Dao
interface LocationPointDao {

    @Insert
    suspend fun insert(point: LocationPoint): Long

    @Query("SELECT COUNT(*) FROM location_points")
    fun observeCount(): Flow<Int>

    @Query("SELECT * FROM location_points ORDER BY timeUtc ASC")
    suspend fun getAll(): List<LocationPoint>

    /** Pozitiile dintr-un interval semideschis, pentru exportul pe zile. */
    @Query("SELECT * FROM location_points WHERE timeUtc >= :fromUtc AND timeUtc < :toUtc ORDER BY timeUtc ASC")
    suspend fun between(fromUtc: Long, toUtc: Long): List<LocationPoint>

    @Query("SELECT MIN(timeUtc) FROM location_points")
    suspend fun earliestTime(): Long?

    @Query("SELECT MAX(timeUtc) FROM location_points")
    suspend fun latestTime(): Long?

    /**
     * Statisticile pozitiilor dintr-un interval.
     *
     * Perioadele nu mai sunt stocate, ci calculate din jurnalul de evenimente,
     * deci distanta si viteza maxima se obtin interogand punctele care cad in
     * intervalul perioadei. Rezultatul nu mai poate fi atribuit gresit:
     * granitele sunt cunoscute cu certitudine in momentul interogarii.
     */
    @Query("""
        SELECT COALESCE(SUM(stepMeters), 0) AS distanceMeters,
               COALESCE(MAX(speedKmh), 0)   AS maxSpeedKmh,
               COUNT(*)                     AS pointCount
        FROM location_points
        WHERE timeUtc >= :fromUtc AND timeUtc < :toUtc
    """)
    suspend fun statsBetween(fromUtc: Long, toUtc: Long): IntervalStats

    /** Politica de retentie: pozitiile mai vechi decat pragul dat se elimina. */
    @Query("DELETE FROM location_points WHERE timeUtc < :beforeUtc")
    suspend fun deleteOlderThan(beforeUtc: Long)
}
