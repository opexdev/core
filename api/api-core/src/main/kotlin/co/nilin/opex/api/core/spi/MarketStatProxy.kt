package co.nilin.opex.api.core.spi

import co.nilin.opex.api.core.inout.PriceStat
import co.nilin.opex.api.core.inout.RankedPairTradeStats
import co.nilin.opex.api.core.inout.TradeVolumeStat
import co.nilin.opex.common.utils.Interval
import java.math.BigDecimal
import java.time.Instant

interface MarketStatProxy {

    suspend fun getMostIncreasedInPricePairs(interval: Interval, limit: Int): List<PriceStat>

    suspend fun getMostDecreasedInPricePairs(interval: Interval, limit: Int): List<PriceStat>

    suspend fun getHighestVolumePair(interval: Interval): TradeVolumeStat?

    suspend fun getTradeCountPair(interval: Interval): TradeVolumeStat?

    suspend fun getPairRankings(
        days: Int,
        categories: Set<String>,
        pairs: Set<String>,
        quote: String?,
        limit: Int,
    ): List<RankedPairTradeStats>

    suspend fun getLastTradePrices(symbols: Set<String>, asOf: Instant): Map<String, BigDecimal>

}