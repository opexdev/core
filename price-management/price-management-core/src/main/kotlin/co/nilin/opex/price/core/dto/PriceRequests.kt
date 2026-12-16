package co.nilin.opex.price.core.dto

import java.time.LocalDateTime

data class HistoryRangeRequest(
    val startTime: LocalDateTime,
    val endTime: LocalDateTime
)

/** One price lookup: the last price of [symbol] saved at or before [at]. */
data class PriceAtItem(
    val symbol: String,
    val at: LocalDateTime
)

data class PriceAtRequest(
    val items: List<PriceAtItem>
)
