package co.nilin.opex.eventlog.core.swap

import java.time.LocalDateTime

interface SwapLogReader {
    suspend fun findBetween(from: LocalDateTime, to: LocalDateTime, limit: Int): List<SwapRecord>

    /** Swaps by txId (the operationId shared by a swap's two movements, e.g. swap:<reservation>). */
    suspend fun findByTxIds(txIds: Collection<String>): List<SwapRecord> = emptyList()
}
