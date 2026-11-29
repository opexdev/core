package co.nilin.opex.price.core.dto

import java.math.BigDecimal
import java.time.LocalDateTime

data class LatestPriceResponse(
    val symbol: String,
    val price: BigDecimal,
    val timestamp: LocalDateTime
)

data class PricePoint(
    val price: BigDecimal,
    val timestamp: LocalDateTime
)

data class PriceHistoryResponse(
    val symbol: String,
    val startTime: LocalDateTime,
    val endTime: LocalDateTime,
    val items: List<PricePoint>
)

data class AllPriceHistoryResponse(
    val startTime: LocalDateTime,
    val endTime: LocalDateTime,
    val items: List<PriceHistoryResponse>
)

data class CrossRateSparkline(
    val symbol: String,
    val isTrendUp: Boolean,
    val changePercent: BigDecimal,
    val prices: List<BigDecimal>,
    val times: List<LocalDateTime>
)

data class PriceAtResult(
    val symbol: String,
    val at: LocalDateTime,
    /** Null when no price of this symbol was saved at or before [at]. */
    val price: BigDecimal?,
    /** When [price] was saved; compare with [at] to see how stale it is. */
    val priceTime: LocalDateTime?
)

data class PriceAtResponse(
    val items: List<PriceAtResult>
)
