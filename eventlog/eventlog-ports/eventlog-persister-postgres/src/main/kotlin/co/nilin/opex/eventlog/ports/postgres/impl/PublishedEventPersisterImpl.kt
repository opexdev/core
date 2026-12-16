package co.nilin.opex.eventlog.ports.postgres.impl

import co.nilin.opex.eventlog.core.spi.PublishedEvent
import co.nilin.opex.eventlog.core.spi.PublishedEventPersister
import co.nilin.opex.eventlog.ports.postgres.dao.PublishedEventRepository
import co.nilin.opex.eventlog.ports.postgres.model.PublishedEventModel
import io.r2dbc.spi.R2dbcException
import kotlinx.coroutines.reactive.awaitFirst
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.stereotype.Component
import java.time.LocalDateTime

@Component
class PublishedEventPersisterImpl(
    private val repository: PublishedEventRepository
) : PublishedEventPersister {

    override suspend fun save(
        topic: String,
        partition: Int,
        offset: Long,
        key: String?,
        payload: String,
        eventTimestamp: LocalDateTime
    ): PublishedEvent {
        val event = PublishedEventModel(
            id = null,
            topic = topic,
            partitionId = partition,
            eventOffset = offset,
            eventKey = key,
            eventPayload = payload,
            eventTimestamp = eventTimestamp,
            createDate = LocalDateTime.now()
        )
        return try {
            repository.save(event).awaitFirst()
        } catch (ex: DataIntegrityViolationException) {
            // Spring reports a repeated event and, say, a missing value with this same exception; only a repeat is fine.
            if ((ex.cause as? R2dbcException)?.sqlState != UNIQUE_VIOLATION) throw ex
            event
        }
    }

    private companion object {
        const val UNIQUE_VIOLATION = "23505"
    }
}
