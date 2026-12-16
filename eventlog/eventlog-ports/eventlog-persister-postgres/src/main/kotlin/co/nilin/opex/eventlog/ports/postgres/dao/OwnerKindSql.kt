package co.nilin.opex.eventlog.ports.postgres.dao

/**
 * Uuids of admins. Only an admin can transfer manually, and a manual transfer always has that admin's own wallet
 * on the other side: it pays a manual deposit and receives a manual withdrawal. (The recorded owner level does not
 * tell: admins registered like users are NATURAL.)
 */
internal const val ADMIN_UUIDS_SQL = """
    select sender_party_id from opex_accounting_transactions
    where transfer_category = 'DEPOSIT_MANUALLY' and sender_party_id is not null
    union
    select receiver_party_id from opex_accounting_transactions
    where transfer_category = 'WITHDRAW_MANUALLY' and receiver_party_id is not null
"""
