package co.nilin.opex.eventlog.core.trade

import java.time.LocalDateTime

interface RichTradeLogReader {
    suspend fun findBetween(from: LocalDateTime, to: LocalDateTime, limit: Int): List<RichTradeRecord>

    /** Trades by execution reference (the operationId shared by a trade's settlement and fee movements). */
    suspend fun findByExecutionReferences(references: Collection<String>): List<RichTradeRecord> = emptyList()
}
