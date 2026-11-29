package co.nilin.opex.eventlog.core.funding

import co.nilin.opex.eventlog.core.accounting.SummaryBucket
import java.math.BigDecimal
import java.time.LocalDateTime

/**
 * Deposit or withdrawal lifecycle snapshots. Every null/empty filter means "no restriction".
 * Time range: after from (exclusive) up to to (inclusive), on occurredAt.
 * With operationId this returns the full status history of one operation.
 */
data class FundingQuery(
    val type: String,
    val from: LocalDateTime? = null,
    val to: LocalDateTime? = null,
    val uuid: String? = null,
    val statuses: Set<String> = emptySet(),
    val currencies: Set<String> = emptySet(),
    val operationId: String? = null,
    /** Owner levels (SYSTEM, NATURAL, LEGAL, UNKNOWN, ...), upper case; latest known level per uuid. */
    val ownerLevels: Set<String> = emptySet(),
    val ascendingByTime: Boolean = false,
    val limit: Int = 500,
    val offset: Int = 0
) {
    init {
        require(type in setOf("DEPOSIT", "WITHDRAW")) { "Unsupported funding type" }
    }
}

data class FundingSummary(
    val period: LocalDateTime?,
    val ownerLevel: String,
    val currency: String,
    val status: String,
    val operationCount: Long,
    val totalAmount: BigDecimal,
    val totalFee: BigDecimal
)

interface FundingQueryReader {
    suspend fun find(query: FundingQuery): List<FundingRecord>

    /** Lifecycle snapshots per period, currency and status (limit/offset/ordering of [query] are ignored). */
    suspend fun summarize(query: FundingQuery, bucket: SummaryBucket): List<FundingSummary>
}
