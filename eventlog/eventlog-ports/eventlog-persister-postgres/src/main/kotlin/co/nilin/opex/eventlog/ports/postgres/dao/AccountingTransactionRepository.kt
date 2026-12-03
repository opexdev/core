package co.nilin.opex.eventlog.ports.postgres.dao

import co.nilin.opex.eventlog.ports.postgres.model.AccountingMovementSummaryModel
import co.nilin.opex.eventlog.ports.postgres.model.AccountingTransactionModel
import org.springframework.data.domain.Pageable
import org.springframework.data.r2dbc.repository.Query
import org.springframework.data.repository.reactive.ReactiveCrudRepository
import org.springframework.stereotype.Repository
import reactor.core.publisher.Mono
import reactor.core.publisher.Flux
import java.time.LocalDateTime

@Repository
interface AccountingTransactionRepository : ReactiveCrudRepository<AccountingTransactionModel, Long> {
    fun findByOccurredAtBetweenOrderByOccurredAtDesc(
        from: LocalDateTime,
        to: LocalDateTime,
        pageable: Pageable
    ): Flux<AccountingTransactionModel>

    fun findByTxIdAndSource(txId: String, source: String): Mono<AccountingTransactionModel>
    fun findByEventIdAndSource(eventId: String, source: String): Mono<AccountingTransactionModel>

    @Query("""
        WITH latest AS (
            SELECT DISTINCT ON (COALESCE(operation_id, source || ':' || COALESCE(reference_id, tx_id))) *
            FROM opex_accounting_transactions
            WHERE type = 'WITHDRAW'
              AND record_role IS DISTINCT FROM 'INTERNAL_MOVEMENT'
              AND COALESCE(lifecycle_transition_at, completed_at, occurred_at) <= :to
            ORDER BY COALESCE(operation_id, source || ':' || COALESCE(reference_id, tx_id)),
                     COALESCE(lifecycle_transition_at, completed_at, occurred_at) DESC,
                     CASE withdraw_status WHEN 'DONE' THEN 3 WHEN 'REJECTED' THEN 2
                          WHEN 'CANCELED' THEN 2 WHEN 'ACCEPTED' THEN 1 ELSE 0 END DESC,
                     id DESC
        )
        SELECT * FROM latest
        WHERE COALESCE(lifecycle_transition_at, completed_at, occurred_at) >= :from
          AND (withdraw_status IN ('ACCEPTED', 'DONE')
               OR (withdraw_status IS NULL AND record_role = 'WITHDRAW_COMPLETION'))
        ORDER BY COALESCE(lifecycle_transition_at, completed_at, occurred_at) DESC, event_id, tx_id
        LIMIT :limit
    """)
    fun findReportableWithdrawals(from: LocalDateTime, to: LocalDateTime, limit: Int): Flux<AccountingTransactionModel>

    /**
     * Movements ordered by (occurred_at, id); a null parameter disables its condition.
     * Must stay in line with summarizeMovements and AccountingMovementFilter.matches (eventlog-core).
     */
    @Query(
        """
        select * from opex_accounting_transactions
        where (:from is null or occurred_at > :from)
            and (:to is null or occurred_at <= :to)
            and (:uuid is null or sender_party_id = :uuid or receiver_party_id = :uuid or user_id = :uuid)
            and (:sides is null or (
                case when :uuid is null then side
                     when sender_party_id = :uuid and receiver_party_id = :uuid then 'INTERNAL'
                     when sender_party_id = :uuid then 'OUT'
                     when receiver_party_id = :uuid then 'IN'
                     else side end) = any(:sides))
            and (:types is null or type = any(:types))
            and (:transferCategories is null or transfer_category = any(:transferCategories))
            and (:currencies is null or asset = any(:currencies) or destination_asset = any(:currencies))
            and (:walletTypes is null
                or (:uuid is null and (sender_wallet_type = any(:walletTypes) or receiver_wallet_type = any(:walletTypes)))
                or (sender_party_id = :uuid and sender_wallet_type = any(:walletTypes))
                or (receiver_party_id = :uuid and receiver_wallet_type = any(:walletTypes)))
            and (:ownerLevels is null
                or upper(sender_owner_level) = any(:ownerLevels) or upper(receiver_owner_level) = any(:ownerLevels))
            and (:operationId is null or operation_id = :operationId)
            and (:source is null or source = :source)
            and (:afterAt is null or occurred_at > :afterAt or (occurred_at = :afterAt and id > :afterId))
        order by occurred_at, id
        limit :limit
        """
    )
    fun findMovements(
        from: LocalDateTime?,
        to: LocalDateTime?,
        uuid: String?,
        sides: Array<String>?,
        types: Array<String>?,
        transferCategories: Array<String>?,
        currencies: Array<String>?,
        walletTypes: Array<String>?,
        ownerLevels: Array<String>?,
        operationId: String?,
        source: String?,
        afterAt: LocalDateTime?,
        afterId: Long?,
        limit: Int
    ): Flux<AccountingTransactionModel>

    /**
     * Count and amount per period, currency, type and side for the same filters as findMovements.
     * period = start of the :interval bucket ('hour' or 'day') in :zone; null when :interval is null.
     * Seen from :uuid, IN rows use the received (destination) asset and amount.
     */
    @Query(
        """
        select case when :interval is null then null else date_trunc(:interval, (occurred_at at time zone :storedZone) at time zone :zone) end as period,
               case when :uuid is not null and receiver_party_id = :uuid and sender_party_id is distinct from :uuid
                    then coalesce(destination_asset, asset) else asset end as currency,
               type as type,
               case when :uuid is null then side
                    when sender_party_id = :uuid and receiver_party_id = :uuid then 'INTERNAL'
                    when sender_party_id = :uuid then 'OUT'
                    when receiver_party_id = :uuid then 'IN'
                    else side end as side,
               upper(coalesce(sender_owner_level, 'UNKNOWN')) as sender_owner_level,
               upper(coalesce(receiver_owner_level, 'UNKNOWN')) as receiver_owner_level,
               count(*) as movement_count,
               coalesce(sum(case when :uuid is not null and receiver_party_id = :uuid and sender_party_id is distinct from :uuid
                                 then coalesce(destination_amount, amount) else amount end), 0) as total_amount
        from opex_accounting_transactions
        where (:from is null or occurred_at > :from)
            and (:to is null or occurred_at <= :to)
            and (:uuid is null or sender_party_id = :uuid or receiver_party_id = :uuid or user_id = :uuid)
            and (:sides is null or (
                case when :uuid is null then side
                     when sender_party_id = :uuid and receiver_party_id = :uuid then 'INTERNAL'
                     when sender_party_id = :uuid then 'OUT'
                     when receiver_party_id = :uuid then 'IN'
                     else side end) = any(:sides))
            and (:types is null or type = any(:types))
            and (:transferCategories is null or transfer_category = any(:transferCategories))
            and (:currencies is null or asset = any(:currencies) or destination_asset = any(:currencies))
            and (:walletTypes is null
                or (:uuid is null and (sender_wallet_type = any(:walletTypes) or receiver_wallet_type = any(:walletTypes)))
                or (sender_party_id = :uuid and sender_wallet_type = any(:walletTypes))
                or (receiver_party_id = :uuid and receiver_wallet_type = any(:walletTypes)))
            and (:ownerLevels is null
                or upper(sender_owner_level) = any(:ownerLevels) or upper(receiver_owner_level) = any(:ownerLevels))
            and (:operationId is null or operation_id = :operationId)
            and (:source is null or source = :source)
        group by 1, 2, 3, 4, 5, 6
        order by 1, 2, 3, 4, 5, 6
        """
    )
    fun summarizeMovements(
        from: LocalDateTime?,
        to: LocalDateTime?,
        uuid: String?,
        sides: Array<String>?,
        types: Array<String>?,
        transferCategories: Array<String>?,
        currencies: Array<String>?,
        walletTypes: Array<String>?,
        ownerLevels: Array<String>?,
        operationId: String?,
        source: String?,
        interval: String?,
        storedZone: String,
        zone: String
    ): Flux<AccountingMovementSummaryModel>
}
