package co.nilin.opex.market.core.spi

import co.nilin.opex.common.utils.Interval
import co.nilin.opex.market.core.inout.*
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDateTime

interface MarketQueryHandler {

    suspend fun getTradeTickerData(interval: Interval): List<PriceChange>?

    suspend fun getTradeTickerDateBySymbol(symbol: String, interval: Interval): PriceChange?

    suspend fun openBidOrders(symbol: String, limit: Int): List<OrderBook>?

    suspend fun openAskOrders(symbol: String, limit: Int): List<OrderBook>?

    suspend fun lastOrder(symbol: String): Order?

    suspend fun recentTrades(symbol: String, limit: Int): List<MarketTrade>?

    suspend fun recentTrades(
        symbol: String?,
        makerUuid: String?,
        takerUuid: String?,
        fromDate: LocalDateTime?,
        toDate: LocalDateTime?,
        excludeSelfTrade: Boolean,
        limit: Int,
        offset: Int,
    ): List<TradeData>?

    suspend fun recentTradesAdmin(
        symbol: String?,
        baseAsset: String?,
        quoteAsset: String?,
        uuid: String?,
        makerUuid: String?,
        takerUuid: String?,
        ouid: String?,
        makerOuid: String?,
        takerOuid: String?,
        fromDate: LocalDateTime?,
        toDate: LocalDateTime?,
        excludeSelfTrade: Boolean,
        ascendingByTime: Boolean,
        limit: Int?,
        offset: Int?,
    ): List<TradeData>?

    suspend fun recentOrdersAdmin(
        uuid: String?,
        symbol: String?,
        ouid: String?,
        fromDate: LocalDateTime?,
        toDate: LocalDateTime?,
        orderType: MatchingOrderType?,
        direction: OrderDirection?,
        ascendingByTime: Boolean,
        limit: Int?,
        offset: Int?,
        status: OrderStatus? = null,
    ): List<OrderData>?

    suspend fun lastPrice(symbol: String?): List<PriceTicker>

    suspend fun getBestPriceForSymbols(symbols: List<String>): List<BestPrice>?

    suspend fun getCandleInfo(
        symbol: String,
        interval: String,
        startTime: Long?,
        endTime: Long?,
        limit: Int,
    ): List<CandleData>

    suspend fun numberOfActiveUsers(interval: Interval): Long

    suspend fun numberOfTrades(interval: Interval, pair: String? = null): Long

    suspend fun numberOfOrders(interval: Interval, pair: String? = null): Long

    suspend fun mostIncreasePrice(interval: Interval, limit: Int): List<PriceStat>?

    suspend fun mostDecreasePrice(interval: Interval, limit: Int): List<PriceStat>?

    suspend fun mostVolume(interval: Interval): TradeVolumeStat?

    suspend fun mostTrades(interval: Interval): TradeVolumeStat?

    suspend fun getPairRankings(
        days: Int,
        categories: Set<String>,
        pairs: Set<String>,
        quote: String?,
        limit: Int,
    ): List<RankedPairTradeStats>

    suspend fun getLastTradePrices(symbols: Set<String>, asOf: Instant): Map<String, BigDecimal>

    suspend fun getWeeklyPriceData(symbol: String): List<PriceTime>

    suspend fun getMonthlyPriceData(symbol: String): List<PriceTime>

    suspend fun getDailyPriceData(symbol: String): List<PriceTime>
}