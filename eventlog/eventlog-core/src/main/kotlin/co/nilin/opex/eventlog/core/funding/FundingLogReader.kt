package co.nilin.opex.eventlog.core.funding

import java.time.LocalDateTime

interface FundingLogReader {
    suspend fun findBetween(from: LocalDateTime, to: LocalDateTime, limit: Int): List<FundingRecord>
    suspend fun findReportable(from: LocalDateTime, to: LocalDateTime, limit: Int): List<FundingRecord>
    suspend fun findOperation(type: String, operationId: String): List<FundingRecord>

    /** Lifecycle snapshots of [type] operations in [status] (e.g. DONE) for the given operation ids. */
    suspend fun findByOperationIds(type: String, status: String, operationIds: Collection<String>): List<FundingRecord> =
        emptyList()
}
