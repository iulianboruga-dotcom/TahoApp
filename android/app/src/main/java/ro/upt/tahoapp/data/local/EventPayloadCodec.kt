package ro.upt.tahoapp.data.local

import org.json.JSONObject
import ro.upt.tahoapp.domain.model.ActivitySource
import ro.upt.tahoapp.domain.model.DriverStatus
import ro.upt.tahoapp.domain.model.EventPayload
import ro.upt.tahoapp.domain.model.EventType

/**
 * Serializeaza continutul unui eveniment in JSON si inapoi.
 *
 * Se foloseste `org.json`, inclus in Android, in loc de o biblioteca de
 * serializare: formatul e simplu, iar o dependenta in plus nu se justifica.
 *
 * Formatul trebuie sa ramana **compatibil inainte**: evenimentele scrise azi
 * vor fi citite si peste un an, iar jurnalul nu se poate rescrie. Un camp nou
 * se adauga cu valoare implicita la citire; un camp existent nu se redenumeste
 * si nu isi schimba intelesul.
 */
object EventPayloadCodec {

    fun encode(payload: EventPayload): String = when (payload) {

        is EventPayload.StatusChanged -> JSONObject().apply {
            put("status", payload.status.name)
            put("source", payload.source.name)
            put("manual", payload.manual)
        }

        is EventPayload.ShiftStarted -> JSONObject().apply {
            put("driverId", payload.driverId)
            payload.vehicleId?.let { put("vehicleId", it) }
            payload.plateNumber?.let { put("plateNumber", it) }
            payload.odometerKm?.let { put("odometerKm", it) }
        }

        is EventPayload.ShiftEnded -> JSONObject().apply {
            payload.odometerKm?.let { put("odometerKm", it) }
            if (payload.automatic) put("automatic", true)
        }

        is EventPayload.HistoryDeclared -> JSONObject().apply {
            put("currentWeekMinutes", payload.currentWeekMinutes)
            put("previousWeekMinutes", payload.previousWeekMinutes)
        }

        EventPayload.Empty -> JSONObject()
    }.toString()

    fun decode(type: EventType, json: String): EventPayload {
        val o = runCatching { JSONObject(json) }.getOrElse { return EventPayload.Empty }

        // O corectie poarta continutul evenimentului pe care il inlocuieste,
        // deci tipul se deduce din campurile prezente.
        val effective = if (type == EventType.CORRECTION) inferType(o) else type

        return when (effective) {
            EventType.STATUS_CHANGED -> EventPayload.StatusChanged(
                status = enumOrDefault(o.optString("status"), DriverStatus.REST),
                source = enumOrDefault(o.optString("source"), ActivitySource.GPS),
                manual = o.optBoolean("manual", false)
            )

            EventType.SHIFT_STARTED -> EventPayload.ShiftStarted(
                driverId = o.optString("driverId"),
                vehicleId = o.optStringOrNull("vehicleId"),
                plateNumber = o.optStringOrNull("plateNumber"),
                odometerKm = if (o.has("odometerKm")) o.optInt("odometerKm") else null
            )

            EventType.SHIFT_ENDED -> EventPayload.ShiftEnded(
                odometerKm = if (o.has("odometerKm")) o.optInt("odometerKm") else null,
                automatic = o.optBoolean("automatic", false)
            )

            EventType.HISTORY_DECLARED -> EventPayload.HistoryDeclared(
                currentWeekMinutes = o.optLong("currentWeekMinutes", 0),
                previousWeekMinutes = o.optLong("previousWeekMinutes", 0)
            )

            EventType.CORRECTION -> EventPayload.Empty
        }
    }

    private fun inferType(o: JSONObject): EventType = when {
        o.has("status") -> EventType.STATUS_CHANGED
        o.has("driverId") -> EventType.SHIFT_STARTED
        o.has("currentWeekMinutes") -> EventType.HISTORY_DECLARED
        o.has("odometerKm") || o.has("automatic") -> EventType.SHIFT_ENDED
        else -> EventType.CORRECTION
    }

    private fun JSONObject.optStringOrNull(key: String): String? =
        if (has(key) && !isNull(key)) getString(key) else null

    private inline fun <reified T : Enum<T>> enumOrDefault(value: String, fallback: T): T =
        runCatching { enumValueOf<T>(value) }.getOrDefault(fallback)
}
