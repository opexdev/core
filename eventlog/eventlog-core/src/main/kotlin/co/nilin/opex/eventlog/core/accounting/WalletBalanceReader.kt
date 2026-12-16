package co.nilin.opex.eventlog.core.accounting

import java.math.BigDecimal
import java.time.LocalDateTime

/** Range: after [from] (exclusive) up to [to] (inclusive). Null/empty filters mean "no restriction". */
data class WalletBalanceQuery(
    val from: LocalDateTime? = null,
    val to: LocalDateTime? = null,
    val uuid: String? = null,
    val currencies: Set<String> = emptySet(),
    val ownerLevels: Set<String> = emptySet(),
    val limit: Int,
    val offset: Int = 0
)

/**
 * One wallet over a period. Opening and closing are balances recorded by the wallet service, so
 * opening + in - out differs from closing only when the balance was changed outside a recorded transfer.
 */
data class WalletBalance(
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
    val closingBalance: BigDecimal
)

interface WalletBalanceReader {
    suspend fun find(query: WalletBalanceQuery): List<WalletBalance>
}
