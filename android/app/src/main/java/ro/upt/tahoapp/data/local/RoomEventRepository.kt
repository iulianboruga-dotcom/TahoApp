package ro.upt.tahoapp.data.local

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import ro.upt.tahoapp.domain.model.Event
import ro.upt.tahoapp.domain.model.EventType
import ro.upt.tahoapp.domain.repository.EventRepository
import java.time.Instant

class RoomEventRepository(private val dao: EventDao) : EventRepository {

    override suspend fun append(event: Event) {
        dao.insert(event.toEntity())
    }

    override fun observeSince(moment: Instant): Flow<List<Event>> =
        dao.observeSince(moment.toEpochMilli()).map { list -> list.map { it.toDomain() } }

    override suspend fun since(moment: Instant): List<Event> =
        dao.since(moment.toEpochMilli()).map { it.toDomain() }

    override suspend fun lastStatusEvent(): Event? =
        dao.lastStatusEvent()?.toDomain()

    override suspend fun unsynced(limit: Int): List<Event> =
        dao.unsynced(limit).map { it.toDomain() }

    override suspend fun markSynced(uuids: List<String>) {
        if (uuids.isNotEmpty()) dao.markSynced(uuids)
    }

    // ------------------------------------------------------------ conversii

    private fun Event.toEntity() = EventEntity(
        uuid = uuid,
        type = type.name,
        occurredAtUtc = occurredAt.toEpochMilli(),
        recordedAtUtc = recordedAt.toEpochMilli(),
        payloadJson = EventPayloadCodec.encode(payload),
        deviceId = deviceId,
        correctsUuid = correctsUuid
    )

    private fun EventEntity.toDomain(): Event {
        val eventType = runCatching { EventType.valueOf(type) }
            .getOrDefault(EventType.STATUS_CHANGED)

        return Event(
            uuid = uuid,
            type = eventType,
            occurredAt = Instant.ofEpochMilli(occurredAtUtc),
            recordedAt = Instant.ofEpochMilli(recordedAtUtc),
            payload = EventPayloadCodec.decode(eventType, payloadJson),
            deviceId = deviceId,
            correctsUuid = correctsUuid
        )
    }
}
