package co.nilin.opex.market.app.controller

import co.nilin.opex.common.OpexError
import co.nilin.opex.common.utils.Interval
import co.nilin.opex.market.core.inout.PriceStat
import co.nilin.opex.market.core.inout.RankedPairTradeStats
import co.nilin.opex.market.core.inout.TradeVolumeStat
import co.nilin.opex.market.core.spi.MarketQueryHandler
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import java.math.BigDecimal
import java.time.Instant

@RestController
@RequestMapping("/v1/stats")
class MarketStatsController(private val marketQueryHandler: MarketQueryHandler) {

    @GetMapping("/price/most-increased")
    suspend fun getMostIncreasedPrices(@RequestParam interval: Interval, @RequestParam limit: Int): List<PriceStat>? {
        return marketQueryHandler.mostIncreasePrice(interval, limit)
    }

    @GetMapping("/price/most-decreased")
    suspend fun getMostDecreasedPrices(@RequestParam interval: Interval, @RequestParam limit: Int): List<PriceStat>? {
        return marketQueryHandler.mostDecreasePrice(interval, limit)
    }

    @GetMapping("/volume/highest")
    suspend fun getHighestVolume(@RequestParam interval: Interval): TradeVolumeStat? {
        return marketQueryHandler.mostVolume(interval)
    }

    @GetMapping("/most-trades")
    suspend fun getMostTrades(@RequestParam interval: Interval): TradeVolumeStat? {
        return marketQueryHandler.mostTrades(interval)
    }

    @PostMapping("/pair-rankings")
    suspend fun getPairRankings(
        @RequestParam days: Int,
        @RequestParam categories: Set<String>,
        @RequestParam(required = false) quote: String?,
        @RequestParam limit: Int,
        @RequestBody pairs: Set<String>,
    ): List<RankedPairTradeStats> {
        if (days !in setOf(1, 7, 30) || limit !in 1..100 ||
            !setOf("GAINERS", "LOSERS", "TOP_VOLUME", "MOST_TRADES").containsAll(categories))
            throw OpexError.BadRequest.exception("Invalid ranking parameters")
        return marketQueryHandler.getPairRankings(days, categories, pairs, quote, limit)
    }

    @PostMapping("/last-trade-prices")
    suspend fun getLastTradePrices(
        @RequestParam(name = "asOf") asOf: Instant,
        @RequestBody symbols: Set<String>,
    ): Map<String, BigDecimal> {
        if (symbols.size > 100)
            throw OpexError.BadRequest.exception("At most 6000 market pairs can be requested")
        return marketQueryHandler.getLastTradePrices(symbols, asOf)
    }
}