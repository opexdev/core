package co.nilin.opex.api.ports.opex.service

import co.nilin.opex.api.core.spi.AccountantProxy
import co.nilin.opex.api.core.spi.ConfigProxy
import co.nilin.opex.api.core.spi.MarketStatProxy
import co.nilin.opex.api.core.spi.MatchingGatewayProxy
import co.nilin.opex.api.ports.opex.data.MarketRankingCategory
import co.nilin.opex.api.ports.opex.data.MarketRankingResponse
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import java.time.Instant
import java.util.concurrent.TimeUnit

private val rankingCacheTtl = TimeUnit.SECONDS.toNanos(30)

@Service
class MarketRankingService(
    private val accountantProxy: AccountantProxy,
    private val matchingGatewayProxy: MatchingGatewayProxy,
    private val marketStatProxy: MarketStatProxy,
    private val configProxy: ConfigProxy,
) {
    private data class Request(val days: Int, val quote: String?, val limit: Int, val category: MarketRankingCategory?)

    private data class CachedRanking(
        val response: Map<MarketRankingCategory, List<MarketRankingResponse>>,
        val expiresAt: Long,
    )

    private val cache = LinkedHashMap<Request, CachedRanking>()

    suspend fun getRankings(
        days: Int,
        quote: String?,
        limit: Int,
        category: MarketRankingCategory?,
    ): Map<MarketRankingCategory, List<MarketRankingResponse>> {
        val request = Request(days, quote, limit, category)
        val startedAt = synchronized(cache) {
            val now = System.nanoTime()
            cache.entries.removeIf { now - it.value.expiresAt >= 0 }
            cache[request]?.let { return it.response }
            now
        }

        val response = loadRankings(request)
        val expiresAt = startedAt + rankingCacheTtl
        synchronized(cache) {
            val current = cache[request]
            if (System.nanoTime() - expiresAt >= 0 || (current != null && current.expiresAt >= expiresAt)) {
                return response
            }
            cache[request] = CachedRanking(response, expiresAt)
        }
        return response
    }

    private suspend fun loadRankings(request: Request): Map<MarketRankingCategory, List<MarketRankingResponse>> =
        coroutineScope {
            val (days, quoteAsset, limit, category) = request
            val asOf = Instant.now()

            val categories = category?.let(::listOf) ?: MarketRankingCategory.entries
            val markets = loadOrFallback(request, "active pairs", emptyMap()) {
                coroutineScope {
                    val pairConfigs = async { accountantProxy.getPairConfigs() }
                    val pairSettings = async { matchingGatewayProxy.getPairSettings() }
                    val activePairs = pairSettings.await().filter { it.isAvailable }.map { it.pair }.toSet()
                    pairConfigs.await()
                        .filter { it.pair in activePairs }
                        .associate {
                            it.pair to MarketRankingResponse(
                                it.pair,
                                it.leftSideWalletSymbol,
                                it.rightSideWalletSymbol
                            )
                        }
                }
            }
            if (markets.isEmpty()) return@coroutineScope categories.associateWith { emptyList() }

            val catalog = markets.keys
            val pending = categories.associateWith { rankingCategory ->
                async {
                    loadOrFallback(request, rankingCategory.name, emptyList()) {
                        when (rankingCategory) {
                            MarketRankingCategory.POPULAR -> configProxy.getPopularPairs(catalog, quoteAsset, limit)
                                .map { markets.getValue(it.pair).copy(favoriteCount = it.favoriteCount) }

                            MarketRankingCategory.NEWEST -> matchingGatewayProxy.getNewestPairs(
                                catalog,
                                quoteAsset,
                                limit
                            )
                                .map { markets.getValue(it.pair).copy(createDate = it.createDate) }

                            else -> marketStatProxy.getPairRankings(
                                days,
                                setOf(rankingCategory.name),
                                catalog,
                                quoteAsset,
                                limit
                            )
                                .map {
                                    markets.getValue(it.symbol).copy(
                                        priceChange = it.priceChange,
                                        priceChangePercent = it.priceChangePercent,
                                        volume = it.volume,
                                        tradeCount = it.tradeCount,
                                    ).forCategory(rankingCategory)
                                }
                        }
                    }
                }
            }

            val ranked = pending.mapValues { (_, result) -> result.await() }
            val symbols = ranked.values.flatten().map { it.pair }.toSet()
            if (symbols.isEmpty()) return@coroutineScope ranked

            val lastPrices = async {
                loadOrFallback(request, "last prices", emptyMap()) {
                    marketStatProxy.getLastTradePrices(symbols, asOf)
                }
            }
            val knownChanges = ranked.values.flatten()
                .mapNotNull { row -> row.priceChangePercent?.let { row.pair to it } }
                .toMap()
            val missingChanges = listOf(MarketRankingCategory.POPULAR, MarketRankingCategory.NEWEST)
                .flatMap { ranked[it].orEmpty() }
                .map { it.pair }
                .toSet() - knownChanges.keys
            val additionalChanges = if (missingChanges.isEmpty()) emptyMap() else {
                loadOrFallback(request, "price change percentages", emptyMap()) {
                    marketStatProxy.getPairRankings(
                        days,
                        setOf(MarketRankingCategory.TOP_VOLUME.name),
                        missingChanges,
                        quoteAsset,
                        missingChanges.size,
                    ).associate { it.symbol to it.priceChangePercent }
                }
            }
            val prices = lastPrices.await()
            ranked.mapValues { (_, entries) ->
                entries.map { row ->
                    row.copy(
                        lastPrice = prices[row.pair],
                        priceChangePercent = row.priceChangePercent ?: knownChanges[row.pair]
                        ?: additionalChanges[row.pair],
                    )
                }
            }
        }

    private suspend fun <T> loadOrFallback(request: Request, source: String, fallback: T, load: suspend () -> T): T =
        try {
            load()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (request.category != null) throw e
            logger.warn("Could not load market ranking data for {}", source, e)
            fallback
        }

    private val logger = LoggerFactory.getLogger(MarketRankingService::class.java)
}
