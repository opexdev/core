package co.nilin.opex.eventlog.ports.postgres.dao

import co.nilin.opex.eventlog.ports.postgres.model.AccountingMovementSummaryModel
import co.nilin.opex.eventlog.ports.postgres.model.AccountingTransactionModel
import co.nilin.opex.eventlog.ports.postgres.model.WalletBalanceModel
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

    /**
     * Opening balance, money in, money out and closing balance per wallet, from the balances recorded with each movement.
     * Opening = balance after the last movement up to :from, or before the first movement when there is none.
     * Movements logged before balances were recorded are left out.
     */
    @Query(
        """
        with admins(uuid) as ($ADMIN_UUIDS_SQL),
        entries as (
            select id, occurred_at, sender_wallet_id as wallet_id, sender_wallet_type as wallet_type,
                   sender_party_id as uuid, sender_owner_level as owner_level, asset as currency,
                   0::numeric as amount_in, amount as amount_out,
                   sender_balance_before as balance_before, sender_balance_after as balance_after
            from opex_accounting_transactions
            where sender_wallet_id is not null and sender_party_id is not null
                and sender_balance_before is not null and sender_balance_after is not null
                and (:to is null or occurred_at <= :to)
                and (:uuid is null or sender_party_id = :uuid)
                and (:currencies is null or asset = any(:currencies))
            union all
            select id, occurred_at, receiver_wallet_id, receiver_wallet_type,
                   receiver_party_id, receiver_owner_level, coalesce(destination_asset, asset),
                   coalesce(destination_amount, amount), 0::numeric,
                   receiver_balance_before, receiver_balance_after
            from opex_accounting_transactions
            where receiver_wallet_id is not null and receiver_party_id is not null
                and receiver_balance_before is not null and receiver_balance_after is not null
                and (:to is null or occurred_at <= :to)
                and (:uuid is null or receiver_party_id = :uuid)
                and (:currencies is null or coalesce(destination_asset, asset) = any(:currencies))
        ),
        before_period as (
            select distinct on (wallet_id) wallet_id, balance_after
            from entries where :from is not null and occurred_at <= :from
            order by wallet_id, occurred_at desc, id desc
        ),
        first_in_period as (
            select distinct on (wallet_id) wallet_id, balance_before
            from entries where :from is null or occurred_at > :from
            order by wallet_id, occurred_at, id
        ),
        last_entry as (
            select distinct on (wallet_id) wallet_id, wallet_type, uuid, owner_level, currency, balance_after
            from entries
            order by wallet_id, occurred_at desc, id desc
        ),
        totals as (
            select wallet_id, sum(amount_in) as total_in, sum(amount_out) as total_out
            from entries where :from is null or occurred_at > :from
            group by wallet_id
        ),
        balances as (
            select l.wallet_id, l.wallet_type, l.uuid, upper(coalesce(l.owner_level, 'UNKNOWN')) as owner_level, l.currency,
                   coalesce(b.balance_after, f.balance_before) as opening_balance,
                   coalesce(t.total_in, 0) as total_in, coalesce(t.total_out, 0) as total_out,
                   l.balance_after as closing_balance
            from last_entry l
                left join before_period b on b.wallet_id = l.wallet_id
                left join first_in_period f on f.wallet_id = l.wallet_id
                left join totals t on t.wallet_id = l.wallet_id
        )
        select b.*, case when owner_level = 'SYSTEM' then 'SYSTEM'
                        when owner_level = 'ADMIN' or uuid in (select uuid from admins) then 'ADMIN'
                        else 'CUSTOMER' end as owner_kind
        from balances b
        where (opening_balance <> 0 or closing_balance <> 0 or total_in <> 0 or total_out <> 0)
            and (:ownerLevels is null or owner_level = any(:ownerLevels))
        order by uuid, currency, wallet_type, wallet_id
        limit :limit offset :offset
        """
    )
    fun findBalances(
        from: LocalDateTime?,
        to: LocalDateTime?,
        uuid: String?,
        currencies: Array<String>?,
        ownerLevels: Array<String>?,
        limit: Int,
        offset: Int
    ): Flux<WalletBalanceModel>
}
