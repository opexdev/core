package co.nilin.opex.eventlog.core.accounting

import java.math.BigDecimal
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/** Whose wallet it is. ADMIN: the wallet that pays manual deposits and receives manual withdrawals. */
enum class OwnerKind { CUSTOMER, ADMIN, SYSTEM }

/** Days are calendar days in [zone], both inclusive. Null/empty filters mean "no restriction". */
data class WalletStatementQuery(
    val fromDay: LocalDate,
    val toDay: LocalDate,
    val zone: ZoneId,
    val uuid: String? = null,
    val currencies: Set<String> = emptySet(),
    val walletTypes: Set<String> = emptySet(),
    val ownerLevels: Set<String> = emptySet(),
    val ownerKinds: Set<OwnerKind> = emptySet(),
    val walletId: String? = null,
    val limit: Int,
    val offset: Int = 0
)

/**
 * One wallet on one day. Opening is the previous day's closing, so opening + in - out differs from closing
 * only when the balance was changed outside a recorded transfer.
 */
data class WalletDailyBalance(
    val day: LocalDate,
    val walletId: String,
    val walletType: String?,
    val uuid: String,
    /** Upper case; UNKNOWN when never recorded. */
    val ownerLevel: String,
    val ownerKind: OwnerKind,
    val currency: String,
    val openingBalance: BigDecimal,
    val totalIn: BigDecimal,
    val totalOut: BigDecimal,
    val closingBalance: BigDecimal,
    /** Movements that day; 0 means the balance was carried over. */
    val movements: Long
)

/** Every wallet of one owner kind and currency on one day, added up. */
data class WalletDailyTotal(
    val day: LocalDate,
    val ownerKind: OwnerKind,
    val currency: String,
    val wallets: Long,
    val openingBalance: BigDecimal,
    val totalIn: BigDecimal,
    val totalOut: BigDecimal,
    val closingBalance: BigDecimal,
    val movements: Long
)

/** One movement seen from one wallet: a transfer between two wallets gives two of these. */
data class WalletMovement(
    val txId: String,
    val occurredAt: LocalDateTime,
    val type: String,
    val transferCategory: String?,
    val transferMethod: String?,
    /** Same id for every movement of one action (a swap's two sides, a trade and its fees); null for order locks. */
    val operationId: String?,
    val reference: String?,
    val walletId: String,
    val walletType: String?,
    val uuid: String,
    val ownerLevel: String,
    val ownerKind: OwnerKind,
    val currency: String,
    val amountIn: BigDecimal,
    val amountOut: BigDecimal,
    val balanceBefore: BigDecimal,
    val balanceAfter: BigDecimal,
    val counterpartyUuid: String?,
    val counterpartyWalletType: String?,
    val counterpartyKind: OwnerKind?
)

interface WalletStatementReader {

    /** One row per wallet and day from the wallet's first movement on, days without movement included. */
    suspend fun dailyBalances(query: WalletStatementQuery): List<WalletDailyBalance>

    /** [dailyBalances] added up per day, owner kind and currency; limit and offset are not used. */
    suspend fun dailyTotals(query: WalletStatementQuery): List<WalletDailyTotal>

    /** Movements of the same wallets and days, oldest first; [types] empty means every type. */
    suspend fun movements(query: WalletStatementQuery, types: Set<AccountingTransactionType> = emptySet()): List<WalletMovement>
}
