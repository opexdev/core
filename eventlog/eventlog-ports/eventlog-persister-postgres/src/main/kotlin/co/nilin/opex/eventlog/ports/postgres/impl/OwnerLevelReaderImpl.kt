package co.nilin.opex.eventlog.ports.postgres.impl

import co.nilin.opex.eventlog.core.accounting.OwnerLevelReader
import co.nilin.opex.eventlog.ports.postgres.dao.OwnerLevelRepository
import kotlinx.coroutines.reactive.awaitFirst
import org.springframework.stereotype.Component

@Component
class OwnerLevelReaderImpl(private val repository: OwnerLevelRepository) : OwnerLevelReader {

    override suspend fun levelsOf(uuids: Collection<String>): Map<String, String> {
        val ids = uuids.filter { it.isNotBlank() }.toSet()
        if (ids.isEmpty()) return emptyMap()
        return repository.findAllById(ids).collectList().awaitFirst()
            .associate { it.uuid to it.level.uppercase() }
    }
}
