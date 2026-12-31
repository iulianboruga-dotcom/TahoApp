package ro.upt.tahoapp.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query

/**
 * Cu ce vehicul a pornit soferul la un moment dat: motocicleta aleasa din
 * notificare („600”, „125”) sau camionul, cu matricula si kilometrajul.
 *
 * Nu face parte din jurnalul tahografului (DA-7): e context pentru meniul Istoric.
 * Drumul cu motocicleta nu e condus in sensul regulamentului.
 */
@Entity(tableName = "vehicle_marks", indices = [Index(value = ["timeUtc"])])
data class VehicleMark(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timeUtc: Long,
    /** `MOTO`, `TRUCK` sau `CONFIRM`. */
    val kind: String,
    /** Numele motocicletei sau matricula camionului. */
    val label: String,
    val odometerKm: Int? = null
) {
    companion object {
        const val MOTO = "MOTO"
        const val TRUCK = "TRUCK"
        /**
         * Confirmarea vehiculului unei curse, din istoric: [timeUtc] e mijlocul
         * cursei, [label] cheia vehiculului din setari (`MOTO1`, `TRUCK1`, `CAR1`…).
         * Cursele se recalculeaza la fiecare deschidere, deci se leaga de un moment,
         * nu de un id.
         */
        const val CONFIRM = "CONFIRM"
    }
}

@Dao
interface VehicleMarkDao {
    @Insert
    suspend fun insert(mark: VehicleMark): Long

    @Query("SELECT * FROM vehicle_marks WHERE timeUtc >= :fromUtc AND timeUtc < :toUtc ORDER BY timeUtc ASC")
    suspend fun between(fromUtc: Long, toUtc: Long): List<VehicleMark>

    @Query("SELECT * FROM vehicle_marks WHERE kind = :kind ORDER BY timeUtc DESC LIMIT 1")
    suspend fun latest(kind: String): VehicleMark?
}
