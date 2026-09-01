package ro.upt.tahoapp.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Jurnalul de evenimente, sub forma in care se stocheaza local.
 *
 * Continutul unui rand nu se modifica niciodata dupa inserare. Singura
 * coloana care se schimba este [synced], care nu face parte din fapt, ci
 * din evidenta transmiterii lui.
 *
 * [uuid] este generat pe telefon si are constrangere de unicitate: aceeasi
 * constrangere face inserarea idempotenta si local, si pe server.
 */
@Entity(
    tableName = "events",
    indices = [
        Index(value = ["uuid"], unique = true),
        Index(value = ["occurredAtUtc"]),
        Index(value = ["synced"])
    ]
)
data class EventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val uuid: String,
    val type: String,
    val occurredAtUtc: Long,
    val recordedAtUtc: Long,
    val payloadJson: String,
    val deviceId: String,
    val correctsUuid: String? = null,
    val synced: Boolean = false
)
