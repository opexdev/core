package co.nilin.opex.api.ports.opex.data

import com.fasterxml.jackson.annotation.JsonInclude
import io.swagger.v3.oas.annotations.media.Schema
import java.math.BigDecimal
import java.time.LocalDateTime

enum class MarketRankingCategory {
    GAINERS, LOSERS, TOP_VOLUME, MOST_TRADES, POPULAR, NEWEST
}

@JsonInclude(JsonInclude.Include.NON_NULL)
data class MarketRankingResponse(
    val pair: String,
    val baseAsset: String,
    val quoteAsset: String,
    @get:JsonInclude(JsonInclude.Include.ALWAYS)
    @get:Schema(requiredMode = Schema.RequiredMode.REQUIRED, nullable = true)
    val lastPrice: BigDecimal? = null,
    val priceChange: BigDecimal? = null,
    @get:JsonInclude(JsonInclude.Include.ALWAYS)
    @get:Schema(requiredMode = Schema.RequiredMode.REQUIRED, nullable = true)
    val priceChangePercent: BigDecimal? = null,
    val volume: BigDecimal? = null,
    val tradeCount: Long? = null,
    val favoriteCount: Long? = null,
    val createDate: LocalDateTime? = null,
) {
    internal fun forCategory(category: MarketRankingCategory): MarketRankingResponse {
        val pairInfo = MarketRankingResponse(pair, baseAsset, quoteAsset, priceChangePercent = priceChangePercent)
        return when (category) {
            MarketRankingCategory.GAINERS, MarketRankingCategory.LOSERS ->
                pairInfo.copy(priceChange = priceChange)
            MarketRankingCategory.TOP_VOLUME -> pairInfo.copy(volume = volume)
            MarketRankingCategory.MOST_TRADES -> pairInfo.copy(tradeCount = tradeCount)
            MarketRankingCategory.POPULAR -> pairInfo.copy(favoriteCount = favoriteCount)
            MarketRankingCategory.NEWEST -> pairInfo.copy(createDate = createDate)
        }
    }
}
