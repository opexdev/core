package co.nilin.opex.profile.ports.postgres.dao

import co.nilin.opex.profile.ports.postgres.model.entity.ActionLimitModel
import co.nilin.opex.profile.core.data.limitation.DefaultActionLimit
import kotlinx.coroutines.flow.Flow
import org.springframework.data.r2dbc.repository.Query
import org.springframework.data.repository.reactive.ReactiveCrudRepository
import org.springframework.stereotype.Repository
import reactor.core.publisher.Mono
import java.time.LocalDateTime

@Repository
interface ActionLimitRepository : ReactiveCrudRepository<ActionLimitModel, Long> {
    @Query("SELECT * FROM action_limits WHERE user_id = :userId AND action NOT IN ('SWAP', 'VOUCHER_REDEEM') ORDER BY id")
    fun findByUserIdOrderById(userId: String): Flow<ActionLimitModel>

    @Query("""SELECT id, user_level, action, period, name, value FROM action_limit_default
        WHERE action NOT IN ('SWAP', 'VOUCHER_REDEEM') AND (CAST(:action AS text) IS NULL OR action = :action) ORDER BY id""")
    fun findDefaultActionLimits(action: String?): Flow<DefaultActionLimit>

    @Query("SELECT * FROM action_limits WHERE id = :id AND action NOT IN ('SWAP', 'VOUCHER_REDEEM') FOR UPDATE")
    fun findByIdForUpdate(id: Long): Mono<ActionLimitModel>

    @Query("""SELECT * FROM action_limits WHERE user_id = :userId AND action NOT IN ('SWAP', 'VOUCHER_REDEEM')
        AND (CAST(:action AS text) IS NULL OR action = :action) AND enabled
        AND (valid_from IS NULL OR valid_from <= :now) AND (valid_until IS NULL OR valid_until > :now)
        ORDER BY id""")
    fun findActiveByUserIdAndAction(userId: String, action: String?, now: LocalDateTime): Flow<ActionLimitModel>

    @Query("""UPDATE action_limits SET enabled = :enabled, updated_by = :actorUuid, last_update_date = :now
        WHERE id = :id RETURNING *""")
    fun updateActionLimitStatus(id: Long, actorUuid: String, enabled: Boolean, now: LocalDateTime): Mono<ActionLimitModel>
}
