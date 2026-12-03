package co.nilin.opex.eventlog.core.trade

import co.nilin.opex.eventlog.core.accounting.SummaryBucket
import java.math.BigDecimal
import java.time.LocalDateTime

/**
 * Trade executions. Every null/empty filter means "no restriction".
 * Time range: after from (exclusive) up to to (inclusive), on the trade time.
 * uuid matches the taker or the maker.
 */
data class RichTradeQuery(
    val from: LocalDateTime? = null,
    val to: LocalDateTime? = null,
    val uuid: String? = null,
    val symbols: Set<String> = emptySet(),
    /** Matches when the taker or the maker has one of these levels (upper case). */
    val ownerLevels: Set<String> = emptySet(),
    val ascendingByTime: Boolean = false,
    val limit: Int = 500,
    val offset: Int = 0
)

/**
 * One row per participant: each trade counts once for its taker and once for its maker.
 * Sum only role = TAKER (or MAKER) for market totals without double counting.
 */
data class RichTradeSummary(
    val period: LocalDateTime?,
    /** Owner level of the participant this row is for. */
    val ownerLevel: String,
    /** TAKER or MAKER. */
    val role: String,
    val symbol: String,
    val baseCurrency: String,
    val quoteCurrency: String,
    val tradeCount: Long,
    /** Sum of matched quantity (base currency). */
    val baseVolume: BigDecimal,
    /** Sum of matched quantity x matched price (quote currency). */
    val quoteVolume: BigDecimal
)

interface RichTradeQueryReader {
    suspend fun find(query: RichTradeQuery): List<RichTradeRecord>

    /** Trades per period and symbol (limit/offset/ordering of [query] are ignored). */
    suspend fun summarize(query: RichTradeQuery, bucket: SummaryBucket): List<RichTradeSummary>
}
