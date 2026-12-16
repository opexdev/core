package co.nilin.opex.eventlog.core.accounting

enum class AccountingTransactionType {
    TRADE,
    SWAP,
    DEPOSIT,
    WITHDRAW,
    REFERRAL,
    FEE,
    REWARD,
    // Internal movements between a party's own wallets; kept for balance reconstruction, not reported as operations.
    WITHDRAW_HOLD,
    ORDER_LOCK,
    // Transfers sent without a category (NO_CATEGORY / NORMAL); exact category kept in transferCategory.
    NO_CATEGORY
}
