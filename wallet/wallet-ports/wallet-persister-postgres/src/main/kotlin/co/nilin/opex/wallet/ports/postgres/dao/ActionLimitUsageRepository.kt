package co.nilin.opex.wallet.ports.postgres.dao

import co.nilin.opex.wallet.core.model.ActionLimitUsageSummary
import co.nilin.opex.wallet.ports.postgres.model.ActionLimitUsageModel
import org.springframework.data.r2dbc.repository.Modifying
import org.springframework.data.r2dbc.repository.Query
import org.springframework.data.repository.reactive.ReactiveCrudRepository
import org.springframework.stereotype.Repository
import reactor.core.publisher.Mono
import reactor.core.publisher.Flux
import java.time.LocalDateTime

@Repository
interface ActionLimitUsageRepository : ReactiveCrudRepository<ActionLimitUsageModel, Long> {
    @Query("SELECT 1 FROM pg_advisory_xact_lock(hashtextextended(:key, 0))")
    fun lockActionLimitUsage(key: String): Mono<Int>

    @Query("""
        SELECT coalesce(sum(used) FILTER (WHERE quote_currency = :valueCurrency), 0) AS used,
               coalesce(bool_or(unpriced_count > 0 OR (quote_currency <> :valueCurrency AND used > 0)), false) AS missing_rate
        FROM action_limit_total
        WHERE actor_uuid = :actorUuid AND action = :action AND period = :period AND period_start = :since
          AND reset_at IS NULL
    """)
    fun getActionLimitUsageSummary(
        actorUuid: String,
        action: String,
        period: String,
        since: LocalDateTime,
        valueCurrency: String
    ): Mono<ActionLimitUsageSummary>

    @Query("""SELECT EXISTS (SELECT 1 FROM action_limit_usage
        WHERE operation_id = :operationId AND actor_uuid = :actorUuid AND action = :action)""")
    fun hasActionLimitUsage(actorUuid: String, action: String, operationId: String): Mono<Boolean>

    @Query("SELECT add_action_limit_totals(:usageId, :dayStart, :weekStart, :monthStart)")
    fun addActionLimitTotals(usageId: Long, dayStart: LocalDateTime, weekStart: LocalDateTime,
                             monthStart: LocalDateTime): Mono<Int>

    @Modifying
    @Query("""INSERT INTO action_limit_total (actor_uuid, action, period, period_start, quote_currency, opened_at)
        VALUES (:actorUuid, :action, :period, :periodStart, :quoteCurrency, :now)
        ON CONFLICT (actor_uuid, action, period, period_start, quote_currency)
        WHERE reset_at IS NULL DO NOTHING""")
    fun ensureActionLimitTotal(actorUuid: String, action: String, period: String, periodStart: LocalDateTime,
                               quoteCurrency: String, now: LocalDateTime): Mono<Int>

    @Modifying
    @Query("""UPDATE action_limit_total SET reset_at = :now, reset_by = :resetBy
        WHERE actor_uuid = :actorUuid AND action = :action AND period = :period AND period_start = :periodStart
          AND reset_at IS NULL""")
    fun closeActionLimitTotals(actorUuid: String, action: String, period: String, periodStart: LocalDateTime,
                               resetBy: String, now: LocalDateTime): Mono<Int>

    @Modifying
    @Query("DELETE FROM action_limit_usage WHERE created_at < :before")
    fun deleteActionLimitUsageBefore(before: LocalDateTime): Mono<Int>

    @Query("""SELECT DISTINCT action || ':' || actor_uuid FROM action_limit_usage
        WHERE operation_id = :operationId AND action IN ('WITHDRAW', 'ADMIN_IMPERSONATED_WITHDRAW')
          AND released_at IS NULL ORDER BY 1""")
    fun findWithdrawalUsageKeys(operationId: String): Flux<String>

    @Modifying
    @Query("""
        WITH released AS (
            UPDATE action_limit_usage SET released_at = :now
            WHERE operation_id = :operationId AND action IN ('WITHDRAW', 'ADMIN_IMPERSONATED_WITHDRAW')
              AND released_at IS NULL
            RETURNING total_ids, amount, conversion_rate
        )
        UPDATE action_limit_total total SET used = total.used - deduction.amount,
               unpriced_count = total.unpriced_count - deduction.unpriced::integer
        FROM (
            SELECT total_id, coalesce(sum(amount * conversion_rate), 0) AS amount,
                   count(*) FILTER (WHERE conversion_rate IS NULL) AS unpriced
            FROM released CROSS JOIN LATERAL unnest(total_ids) AS ids(total_id)
            GROUP BY total_id
        ) deduction WHERE total.id = deduction.total_id
    """)
    fun releaseWithdrawalLimitUsage(operationId: String, now: LocalDateTime): Mono<Int>
}
