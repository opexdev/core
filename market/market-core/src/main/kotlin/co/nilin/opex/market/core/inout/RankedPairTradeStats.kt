package co.nilin.opex.market.core.inout

import java.math.BigDecimal

data class RankedPairTradeStats(
    val category: String,
    val symbol: String,
    val priceChange: BigDecimal?,
    val priceChangePercent: BigDecimal?,
    val volume: BigDecimal,
    val tradeCount: Long,
)