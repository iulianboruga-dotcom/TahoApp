package ro.upt.tahoapp.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Pozitie bruta primita de la Location API.
 *
 * Se pastreaza pentru diagnosticare si pentru calculul distantelor. Spre
 * deosebire de jurnalul de evenimente, acest tabel **poate fi curatat**:
 * pozitiile sunt date de masurare, nu evidenta timpului de munca, iar nicio
 * afirmatie despre orele conduse nu depinde de existenta lor.
 *
 * Politica de retentie: 30 de zile.
 */
@Entity(
    tableName = "location_points",
    indices = [Index(value = ["timeUtc"])]
)
data class LocationPoint(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timeUtc: Long,
    val latitude: Double,
    val longitude: Double,
    val speedKmh: Double,
    val stepMeters: Double,
    val accuracyMeters: Float,
    val altitude: Double,
    val bearing: Float,

    /**
     * Modul GPS aplicat efectiv cand s-a primit pozitia — `MAXIM`, `MODERAT`,
     * `NIGHT` sau `CUSTOM`. Gol pentru pozitiile anterioare versiunii 5.
     */
    @ColumnInfo(defaultValue = "''")
    val gpsMode: String = "",

    /** Nivelul bateriei, in procente; -1 daca nu se cunoaste. */
    @ColumnInfo(defaultValue = "-1")
    val batteryPct: Int = -1
)
