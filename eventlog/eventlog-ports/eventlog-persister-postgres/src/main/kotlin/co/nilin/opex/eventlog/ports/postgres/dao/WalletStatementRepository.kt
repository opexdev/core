package co.nilin.opex.eventlog.ports.postgres.dao

import co.nilin.opex.eventlog.ports.postgres.model.AccountingTransactionModel
import co.nilin.opex.eventlog.ports.postgres.model.WalletDailyBalanceModel
import co.nilin.opex.eventlog.ports.postgres.model.WalletDailyTotalModel
import co.nilin.opex.eventlog.ports.postgres.model.WalletMovementModel
import org.springframework.data.r2dbc.repository.Query
import org.springframework.data.repository.reactive.ReactiveCrudRepository
import org.springframework.stereotype.Repository
import reactor.core.publisher.Flux
import java.time.LocalDate
import java.time.LocalDateTime

/**
 * Wallet statements from the balances recorded with each movement (movements logged without balances are left out).
 * Each transfer is read twice, once per wallet. A null parameter disables its condition.
 */
@Repository
interface WalletStatementRepository : ReactiveCrudRepository<AccountingTransactionModel, Long> {

    /**
     * One row per wallet and day (:fromDay..:toDay, inclusive, in :zone) from the wallet's first movement on.
     * Days without movement carry the last closing balance. :until = end of :toDay as stored (exclusive).
     */
    @Query(
        """
        $DAILY_BALANCES_SQL
        order by d.day, w.uuid, w.currency, w.wallet_type, w.wallet_id
        limit :limit offset :offset
        """
    )
    fun findDailyBalances(
        fromDay: LocalDate,
        toDay: LocalDate,
        until: LocalDateTime,
        uuid: String?,
        walletId: String?,
        walletTypes: Array<String>?,
        currencies: Array<String>?,
        ownerLevels: Array<String>?,
        ownerKinds: Array<String>?,
        storedZone: String,
        zone: String,
        limit: Int,
        offset: Int
    ): Flux<WalletDailyBalanceModel>

    /** The rows of [findDailyBalances] added up per day, owner kind and currency; not paged. */
    @Query(
        """
        select day, owner_kind, currency, count(*) as wallets,
               sum(opening_balance) as opening_balance, sum(total_in) as total_in, sum(total_out) as total_out,
               sum(closing_balance) as closing_balance, sum(movements)::bigint as movements
        from (
        $DAILY_BALANCES_SQL
        ) daily
        group by day, owner_kind, currency
        order by day, owner_kind, currency
        """
    )
    fun findDailyTotals(
        fromDay: LocalDate,
        toDay: LocalDate,
        until: LocalDateTime,
        uuid: String?,
        walletId: String?,
        walletTypes: Array<String>?,
        currencies: Array<String>?,
        ownerLevels: Array<String>?,
        ownerKinds: Array<String>?,
        storedZone: String,
        zone: String
    ): Flux<WalletDailyTotalModel>

    /** Movements from :since (inclusive) until :until (exclusive), both as stored, oldest first. */
    @Query(
        """
        with admins(uuid) as ($ADMIN_UUIDS_SQL),
        legs as (
            select id, 0 as leg, tx_id, occurred_at, type, transfer_category, transfer_method, operation_id,
                   coalesce(business_ref, reference_id) as reference,
                   sender_wallet_id as wallet_id, sender_wallet_type as wallet_type, sender_party_id as uuid,
                   upper(coalesce(sender_owner_level, 'UNKNOWN')) as owner_level, asset as currency,
                   0::numeric as amount_in, amount as amount_out,
                   sender_balance_before as balance_before, sender_balance_after as balance_after,
                   receiver_party_id as counterparty_uuid, receiver_wallet_type as counterparty_wallet_type,
                   upper(receiver_owner_level) as counterparty_level
            from opex_accounting_transactions
            where sender_wallet_id is not null and sender_party_id is not null
                and sender_balance_before is not null and sender_balance_after is not null
                and occurred_at >= :since and occurred_at < :until
                and (:uuid is null or sender_party_id = :uuid)
            union all
            select id, 1, tx_id, occurred_at, type, transfer_category, transfer_method, operation_id,
                   coalesce(business_ref, reference_id),
                   receiver_wallet_id, receiver_wallet_type, receiver_party_id,
                   upper(coalesce(receiver_owner_level, 'UNKNOWN')), coalesce(destination_asset, asset),
                   coalesce(destination_amount, amount), 0::numeric,
                   receiver_balance_before, receiver_balance_after,
                   sender_party_id, sender_wallet_type,
                   upper(sender_owner_level)
            from opex_accounting_transactions
            where receiver_wallet_id is not null and receiver_party_id is not null
                and receiver_balance_before is not null and receiver_balance_after is not null
                and occurred_at >= :since and occurred_at < :until
                and (:uuid is null or receiver_party_id = :uuid)
        ),
        movements as (
            select l.*, case when owner_level = 'SYSTEM' then 'SYSTEM'
                        when owner_level = 'ADMIN' or uuid in (select uuid from admins) then 'ADMIN'
                        else 'CUSTOMER' end as owner_kind,
                   case when counterparty_uuid is null then null
                        when counterparty_level = 'SYSTEM' then 'SYSTEM'
                        when counterparty_level = 'ADMIN' or counterparty_uuid in (select uuid from admins) then 'ADMIN'
                        else 'CUSTOMER' end as counterparty_kind
            from legs l
        )
        select * from movements
        where (:walletId is null or wallet_id = :walletId)
            and (:walletTypes is null or upper(wallet_type) = any(:walletTypes))
            and (:currencies is null or currency = any(:currencies))
            and (:ownerLevels is null or owner_level = any(:ownerLevels))
            and (:ownerKinds is null or owner_kind = any(:ownerKinds))
            and (:types is null or type = any(:types))
        order by occurred_at, id, leg
        limit :limit offset :offset
        """
    )
    fun findMovements(
        since: LocalDateTime,
        until: LocalDateTime,
        uuid: String?,
        walletId: String?,
        walletTypes: Array<String>?,
        currencies: Array<String>?,
        ownerLevels: Array<String>?,
        ownerKinds: Array<String>?,
        types: Array<String>?,
        limit: Int,
        offset: Int
    ): Flux<WalletMovementModel>
}
