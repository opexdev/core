package co.nilin.opex.profile.core.spi

import co.nilin.opex.profile.core.data.limitation.*

interface ActionLimitPersister {
    suspend fun findActiveActionLimits(userId: String, action: LimitAction? = null): List<ActionLimitRule>
    suspend fun findDefaultActionLimits(action: LimitAction? = null): List<DefaultActionLimit>
    suspend fun findByUserId(userId: String): List<ActionLimitResponse>
    suspend fun findHistoryByUserId(
        userId: String,
        actions: List<LimitAction>,
        offset: Int,
        size: Int
    ): List<ActionLimitResponse>
    suspend fun findByIdForUpdate(id: Long): ActionLimitResponse?
    suspend fun save(
        userId: String,
        actorUuid: String,
        request: ActionLimitRequest,
        previous: ActionLimitResponse?
    ): ActionLimitResponse
    suspend fun updateActionLimitStatus(id: Long, actorUuid: String, enabled: Boolean): ActionLimitResponse
}
