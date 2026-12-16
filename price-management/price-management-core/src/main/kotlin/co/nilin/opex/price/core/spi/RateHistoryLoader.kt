package co.nilin.opex.price.core.spi

import co.nilin.opex.price.core.dto.RateHistory
import java.time.LocalDateTime

interface RateHistoryLoader {
    suspend fun loadRateHistory(symbol: String, limit: Int = 100): List<RateHistory>
    suspend fun loadLatest(symbol: String): RateHistory?
    suspend fun loadLatestForAllSymbols(): List<RateHistory>
    suspend fun loadHistory(symbol: String, startTime: LocalDateTime, endTime: LocalDateTime): List<RateHistory>
    suspend fun loadHistoryForAllSymbols(startTime: LocalDateTime, endTime: LocalDateTime): List<RateHistory>

    /** For each (symbol, at), the last price saved at or before [at]; null when there is none. Same order as [items]. */
    suspend fun loadPricesAt(items: List<Pair<String, LocalDateTime>>): List<RateHistory?>
}
