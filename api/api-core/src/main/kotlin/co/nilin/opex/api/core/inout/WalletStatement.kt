package co.nilin.opex.api.core.inout

import java.math.BigDecimal
import java.time.LocalDate
import java.time.LocalDateTime

// ---------------------------------------------------------------- wallet statements (premium accounting-report)

/** Whose wallet it is; ADMIN: the owner who pays manual deposits and receives manual withdrawals. */
enum class WalletOwnerKind { CUSTOMER, ADMIN, SYSTEM }

/** Calendar days in [timezone], both inclusive; null/empty means no restriction (days: today). */
data class WalletStatementRequest(
    val from: LocalDate? = null,
    val to: LocalDate? = null,
    val timezone: String? = null,
    val uuid: String? = null,
    val currency: List<String> = emptyList(),
    val walletType: List<String> = emptyList(),
    val ownerKind: List<WalletOwnerKind> = emptyList(),
    val walletId: String? = null,
    val limit: Int = 500,
    val offset: Int = 0
)

/** One wallet on one day. */
data class WalletDailyBalance(
    /** yyyy-MM-dd, a calendar day in the requested timezone (text, because a day is not a moment). */
    val day: String,
    val ownerUuid: String,
    val ownerKind: WalletOwnerKind,
    val ownerType: String,
    val walletType: String?,
    val walletId: String,
    val currency: String,
    val openingBalance: BigDecimal,
    val totalIn: BigDecimal,
    val totalOut: BigDecimal,
    val closingBalance: BigDecimal,
    /** Closing - (opening + in - out): not 0 means the balance was changed outside a recorded transfer. */
    val difference: BigDecimal,
    /** Movements that day; 0 means the balance was carried over from the day before. */
    val movements: Long,
    /** Closing balance valued at the end of the day (now, for today). */
    val closingValue: AccountingValuation
)

/** What customers, admins or the system held of one currency on one day. */
data class WalletDailyTotal(
    /** yyyy-MM-dd, a calendar day in the requested timezone. */
    val day: String,
    val ownerKind: WalletOwnerKind,
    val currency: String,
    val wallets: Long,
    val openingBalance: BigDecimal,
    /** Includes moves between wallets of the same group, e.g. an order lock or a trade between two customers. */
    val totalIn: BigDecimal,
    val totalOut: BigDecimal,
    val closingBalance: BigDecimal,
    /** Closing - opening: what the group really gained or lost that day. */
    val change: BigDecimal,
    /** Closing - (opening + in - out): not 0 means a balance was changed outside a recorded transfer. */
    val difference: BigDecimal,
    val movements: Long,
    /** Closing balance valued at the end of the day (now, for today). */
    val closingValue: AccountingValuation
)

/** One movement seen from one wallet; a transfer gives one row for each of its two wallets. */
data class WalletStatementMovement(
    val txId: String,
    val date: LocalDateTime,
    val action: String,
    /** Same id for every movement of one action; null for order locks (see [reference]). */
    val actionId: String?,
    val reference: String?,
    val ownerUuid: String,
    val ownerKind: WalletOwnerKind,
    val ownerType: String,
    val walletType: String?,
    val walletId: String,
    val currency: String,
    val amountIn: BigDecimal,
    val amountOut: BigDecimal,
    val balanceBefore: BigDecimal,
    val balanceAfter: BigDecimal,
    /** [balanceAfter] valued at that moment. */
    val balanceAfterValue: AccountingValuation,
    val counterpartyUuid: String?,
    val counterpartyKind: WalletOwnerKind?,
    val counterpartyWalletType: String?
)
