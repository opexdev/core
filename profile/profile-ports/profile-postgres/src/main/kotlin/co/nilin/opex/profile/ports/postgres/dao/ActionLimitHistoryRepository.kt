package co.nilin.opex.profile.ports.postgres.dao

import co.nilin.opex.profile.core.data.limitation.LimitAction
import co.nilin.opex.profile.ports.postgres.model.history.ActionLimitHistory
import kotlinx.coroutines.flow.Flow
import org.springframework.data.domain.Pageable
import org.springframework.data.repository.reactive.ReactiveCrudRepository
import org.springframework.stereotype.Repository

@Repository
interface ActionLimitHistoryRepository : ReactiveCrudRepository<ActionLimitHistory, Long> {
    fun findByUserIdAndActionIn(userId: String, actions: List<LimitAction>, pageable: Pageable): Flow<ActionLimitHistory>
}
