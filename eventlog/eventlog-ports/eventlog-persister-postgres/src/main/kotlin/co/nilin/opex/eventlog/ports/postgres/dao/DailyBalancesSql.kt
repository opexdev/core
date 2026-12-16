package co.nilin.opex.eventlog.ports.postgres.dao

/** One row per wallet and day, unordered; the parameters are described at WalletStatementRepository.findDailyBalances. */
internal const val DAILY_BALANCES_SQL = """
        with admins(uuid) as ($ADMIN_UUIDS_SQL),
        entries as (
            select id, occurred_at, sender_wallet_id as wallet_id, sender_wallet_type as wallet_type,
                   sender_party_id as uuid, sender_owner_level as owner_level, asset as currency,
                   0::numeric as amount_in, amount as amount_out,
                   sender_balance_before as balance_before, sender_balance_after as balance_after
            from opex_accounting_transactions
            where sender_wallet_id is not null and sender_party_id is not null
                and sender_balance_before is not null and sender_balance_after is not null
                and occurred_at < :until
                and (:uuid is null or sender_party_id = :uuid)
                and (:walletId is null or sender_wallet_id = :walletId)
                and (:walletTypes is null or upper(sender_wallet_type) = any(:walletTypes))
                and (:currencies is null or asset = any(:currencies))
            union all
            select id, occurred_at, receiver_wallet_id, receiver_wallet_type,
                   receiver_party_id, receiver_owner_level, coalesce(destination_asset, asset),
                   coalesce(destination_amount, amount), 0::numeric,
                   receiver_balance_before, receiver_balance_after
            from opex_accounting_transactions
            where receiver_wallet_id is not null and receiver_party_id is not null
                and receiver_balance_before is not null and receiver_balance_after is not null
                and occurred_at < :until
                and (:uuid is null or receiver_party_id = :uuid)
                and (:walletId is null or receiver_wallet_id = :walletId)
                and (:walletTypes is null or upper(receiver_wallet_type) = any(:walletTypes))
                and (:currencies is null or coalesce(destination_asset, asset) = any(:currencies))
        ),
        active_days as (
            select wallet_id, ((occurred_at at time zone :storedZone) at time zone :zone)::date as day,
                   sum(amount_in) as total_in, sum(amount_out) as total_out, count(*) as movements,
                   (array_agg(balance_before order by occurred_at, id))[1] as first_before,
                   (array_agg(balance_after order by occurred_at desc, id desc))[1] as last_after
            from entries
            group by 1, 2
        ),
        spans as (
            select a.*, lag(last_after) over w as previous_closing, lead(day) over w as next_day
            from active_days a
            window w as (partition by wallet_id order by day)
        ),
        wallets as (
            select distinct on (wallet_id) wallet_id, wallet_type, uuid,
                   upper(coalesce(owner_level, 'UNKNOWN')) as owner_level, currency
            from entries
            order by wallet_id, occurred_at desc, id desc
        ),
        owners as (
            select w.*, case when owner_level = 'SYSTEM' then 'SYSTEM'
                        when owner_level = 'ADMIN' or uuid in (select uuid from admins) then 'ADMIN'
                        else 'CUSTOMER' end as owner_kind
            from wallets w
        )
        select d.day::date as day, w.wallet_id, w.wallet_type, w.uuid, w.owner_level, w.owner_kind, w.currency,
               case when d.day = s.day then coalesce(s.previous_closing, s.first_before) else s.last_after end as opening_balance,
               case when d.day = s.day then s.total_in else 0 end as total_in,
               case when d.day = s.day then s.total_out else 0 end as total_out,
               s.last_after as closing_balance,
               case when d.day = s.day then s.movements else 0 end as movements
        from spans s
            join owners w on w.wallet_id = s.wallet_id
            cross join lateral generate_series(
                greatest(s.day, cast(:fromDay as date))::timestamp,
                least(s.next_day - 1, cast(:toDay as date))::timestamp,
                interval '1 day') as d(day)
        where (:ownerLevels is null or w.owner_level = any(:ownerLevels))
            and (:ownerKinds is null or w.owner_kind = any(:ownerKinds))
"""
