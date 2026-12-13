package co.nilin.opex.eventlog.core.swap

import co.nilin.opex.eventlog.core.accounting.SummaryBucket
import java.math.BigDecimal
import java.time.LocalDateTime

/**
 * Completed OTC swaps. Every null/empty filter means "no restriction".
 * Time range: after from (exclusive) up to to (inclusive), on the swap capture time.
 * uuid matches the customer or the recipient.
 */
data class SwapQuery(
    val from: LocalDateTime? = null,
    val to: LocalDateTime? = null,
    val uuid: String? = null,
    val currencies: Set<String> = emptySet(),
    /** Owner levels (SYSTEM, NATURAL, LEGAL, UNKNOWN, ...), upper case; latest known level per uuid. */
    val ownerLevels: Set<String> = emptySet(),
    val ascendingByTime: Boolean = false,
    val limit: Int = 500,
    val offset: Int = 0
)

data class SwapSummary(
    val period: LocalDateTime?,
    /** Owner level of the customer. */
    val ownerLevel: String,
    val sourceCurrency: String,
    val destCurrency: String,
    val swapCount: Long,
    val totalSourceAmount: BigDecimal,
    val totalDestAmount: BigDecimal
)

/** The market at the moment of a swap: the last trade between its two currencies, self-trades left out. */
data class SwapMarketPrice(
    val baseAsset: String,
    val quoteAsset: String,
    /** Quote per one base. */
    val price: BigDecimal,
    val tradeDate: LocalDateTime
)

interface SwapQueryReader {
    suspend fun find(query: SwapQuery): List<SwapRecord>

    /** Market prices by swap txId; swaps whose currencies had not traded yet are absent. */
    suspend fun marketPrices(txIds: Collection<String>): Map<String, SwapMarketPrice>

    /** Swaps per period and currency pair (limit/offset/ordering of [query] are ignored). */
    suspend fun summarize(query: SwapQuery, bucket: SummaryBucket): List<SwapSummary>
}
