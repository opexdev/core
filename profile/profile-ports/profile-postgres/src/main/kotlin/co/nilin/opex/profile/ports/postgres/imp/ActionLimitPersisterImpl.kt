package co.nilin.opex.profile.ports.postgres.imp

import co.nilin.opex.common.OpexError
import co.nilin.opex.profile.core.data.limitation.*
import co.nilin.opex.profile.core.spi.ActionLimitPersister
import co.nilin.opex.profile.ports.postgres.dao.ActionLimitHistoryRepository
import co.nilin.opex.profile.ports.postgres.dao.ActionLimitRepository
import co.nilin.opex.profile.ports.postgres.utils.*
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.reactive.awaitFirst
import kotlinx.coroutines.reactive.awaitFirstOrNull
import org.springframework.dao.DuplicateKeyException
import org.springframework.data.domain.PageRequest
import org.springframework.data.domain.Sort
import java.time.LocalDateTime
import org.springframework.stereotype.Component

@Component
class ActionLimitPersisterImpl(
    private val repository: ActionLimitRepository,
    private val historyRepository: ActionLimitHistoryRepository
) : ActionLimitPersister {
    override suspend fun findActiveActionLimits(userId: String, action: LimitAction?) =
        repository.findActiveByUserIdAndAction(userId, action?.name, LocalDateTime.now()).map { it.toActionLimitRule() }.toList()

    override suspend fun findDefaultActionLimits(action: LimitAction?) =
        repository.findDefaultActionLimits(action?.name).toList()

    override suspend fun findByUserId(userId: String) =
        repository.findByUserIdOrderById(userId).map { it.toActionLimitResponse() }.toList()

    override suspend fun findHistoryByUserId(
        userId: String,
        actions: List<LimitAction>,
        offset: Int,
        size: Int
    ) =
        historyRepository.findByUserIdAndActionIn(
            userId, actions, PageRequest.of(offset, size, Sort.by(Sort.Direction.DESC, "revision"))
        ).map { it.toActionLimitResponse() }.toList()

    override suspend fun findByIdForUpdate(id: Long) = repository.findByIdForUpdate(id).awaitFirstOrNull()?.toActionLimitResponse()

    override suspend fun save(
        userId: String,
        actorUuid: String,
        request: ActionLimitRequest,
        previous: ActionLimitResponse?
    ): ActionLimitResponse {
        val row = request.toActionLimitModel(userId, actorUuid, previous)
        return try {
            repository.save(row).awaitFirst().toActionLimitResponse()
        } catch (e: DuplicateKeyException) {
            throw OpexError.InvalidRequestBody.exception()
        }
    }

    override suspend fun updateActionLimitStatus(id: Long, actorUuid: String, enabled: Boolean) =
        repository.updateActionLimitStatus(id, actorUuid, enabled, LocalDateTime.now()).awaitFirst().toActionLimitResponse()
}
