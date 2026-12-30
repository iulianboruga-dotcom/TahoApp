package ro.upt.tahoapp.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/**
 * Agregatele de senzori ale unei secunde — vezi `SensorWindow` si docs/11.
 *
 * Ca pozitiile, sunt date de masurare, nu evidenta timpului de munca: tabelul
 * poate fi curatat fara sa se piarda nimic din jurnal.
 */
@Entity(tableName = "sensor_seconds", indices = [Index(value = ["timeUtc"])])
data class SensorSecondRow(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timeUtc: Long,
    val accSamples: Int,
    val axRms: Double?, val ayRms: Double?, val azRms: Double?,
    val axVar: Double?, val ayVar: Double?, val azVar: Double?,
    val accMagMean: Double?, val accMagMin: Double?, val accMagMax: Double?,
    val gyroSamples: Int,
    val gxRms: Double?, val gyRms: Double?, val gzRms: Double?
)

@Dao
interface SensorSecondDao {
    @Insert
    suspend fun insert(row: SensorSecondRow)

    @Query("SELECT * FROM sensor_seconds WHERE timeUtc >= :fromUtc AND timeUtc < :toUtc ORDER BY timeUtc ASC")
    suspend fun between(fromUtc: Long, toUtc: Long): List<SensorSecondRow>

    @Query("SELECT MIN(timeUtc) FROM sensor_seconds")
    suspend fun earliestTime(): Long?

    @Query("SELECT MAX(timeUtc) FROM sensor_seconds")
    suspend fun latestTime(): Long?
}

/**
 * Un loc salvat de sofer: parcarea camionului, un depozit, alt loc frecvent.
 *
 * Baza viitoarelor functii „inteligente”: stiind unde parcheaza si unde
 * incarca, aplicatia poate deduce mai bine daca soferul e inca la lucru.
 * Spre deosebire de jurnal, locurile se pot redenumi si sterge.
 */
@Entity(tableName = "places")
data class Place(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    /** `ACASA`, `PARCARE` (parcarea camionului), `DEPOZIT` sau `ALTUL` — vezi `PlaceKinds`. */
    val kind: String,
    val latitude: Double,
    val longitude: Double,
    /** Precizia pozitiei in momentul salvarii, in metri. */
    val accuracyM: Float,
    val createdUtc: Long
)

@Dao
interface PlaceDao {
    @Query("SELECT * FROM places ORDER BY createdUtc DESC")
    fun observeAll(): Flow<List<Place>>

    @Query("SELECT * FROM places ORDER BY createdUtc DESC")
    suspend fun getAll(): List<Place>

    @Insert
    suspend fun insert(place: Place): Long

    @Query("UPDATE places SET name = :name, kind = :kind WHERE id = :id")
    suspend fun update(id: Long, name: String, kind: String)

    @Query("DELETE FROM places WHERE id = :id")
    suspend fun delete(id: Long)
}
