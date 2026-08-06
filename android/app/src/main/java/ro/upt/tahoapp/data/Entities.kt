package ro.upt.tahoapp.data

import androidx.room.Entity
import androidx.room.PrimaryKey

/** Tipul unei perioade inregistrate. */
enum class SegmentType { DRIVING, REST }

/**
 * O perioada continua de condus sau de repaus.
 * endUtc == null inseamna perioada in desfasurare.
 */
@Entity(tableName = "segments")
data class Segment(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val type: String,
    val startUtc: Long,
    val endUtc: Long? = null,
    val distanceMeters: Double = 0.0,
    val maxSpeedKmh: Double = 0.0,
    val pointCount: Int = 0
)

/** Tipul perioadei, sub forma de enum. */
fun Segment.segmentType(): SegmentType = SegmentType.valueOf(type)

fun Segment.isDriving(): Boolean = type == SegmentType.DRIVING.name

/** Durata in milisecunde; pentru perioada in curs se calculeaza pana la [now]. */
fun Segment.durationMs(now: Long = System.currentTimeMillis()): Long = (endUtc ?: now) - startUtc

/** Punct brut primit de la Location API. Se pastreaza pentru analiza ulterioara. */
@Entity(tableName = "location_points")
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
    val segmentId: Long?
)
