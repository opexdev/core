package co.nilin.opex.eventlog.app.service

import co.nilin.opex.eventlog.core.accounting.*
import co.nilin.opex.eventlog.core.funding.FundingLogReader
import co.nilin.opex.eventlog.core.swap.SwapLogReader
import co.nilin.opex.eventlog.core.trade.RichTradeLogReader
import org.springframework.stereotype.Component
import java.time.LocalDateTime

@Component
class AccountingMovementQueryService(
    private val movementReader: AccountingMovementReader,
    private val accountingEventFeedService: AccountingEventFeedService,
    private val richTradeLogReader: RichTradeLogReader? = null,
    private val swapLogReader: SwapLogReader? = null,
    private val fundingLogReader: FundingLogReader? = null
) {

    companion object {
        const val DEFAULT_PAGE_SIZE = 500
        const val MAX_PAGE_SIZE = 5_000
        /** The operation feed is bounded by the existing feed service. */
        const val OPERATION_FEED_CAP = 10_000
        private val OPERATION_FROM_FLOOR: LocalDateTime = LocalDateTime.of(1970, 1, 1, 0, 0)
    }

    suspend fun find(
        filter: AccountingMovementFilter,
        view: MovementView,
        cursor: String?,
        size: Int?
    ): AccountingMovementPage {
        val pageSize = (size ?: DEFAULT_PAGE_SIZE).coerceIn(1, MAX_PAGE_SIZE)
        val page = when (view) {
            MovementView.RAW -> findRaw(filter, cursor, pageSize)
            MovementView.OPERATION -> findOperations(filter, cursor, pageSize)
        }
        return page.copy(items = withDetails(page.items))
    }

    /**
     * Adds each movement's parent context (trade side, swap rate, parent date) with one batch lookup per kind:
     * trades and swaps by operationId, deposits and withdrawals by their DONE snapshot.
     */
    private suspend fun withDetails(items: List<AccountingMovement>): List<AccountingMovement> {
        if (items.isEmpty()) return items
        fun idsOf(vararg types: AccountingTransactionType) = items.map { it.transaction }
            .filter { it.type in types }.mapNotNull { it.operationId?.takeIf { id -> id.isNotBlank() } }.toSet()

        val trades = richTradeLogReader
            ?.findByExecutionReferences(idsOf(AccountingTransactionType.TRADE, AccountingTransactionType.FEE))
            .orEmpty().associateBy { it.executionReference }
        val swaps = swapLogReader?.findByTxIds(idsOf(AccountingTransactionType.SWAP)).orEmpty().associateBy { it.txId }
        val deposits = fundingLogReader?.findByOperationIds("DEPOSIT", "DONE", idsOf(AccountingTransactionType.DEPOSIT))
            .orEmpty().associateBy { it.operationId }
        val withdrawals = fundingLogReader?.findByOperationIds("WITHDRAW", "DONE", idsOf(AccountingTransactionType.WITHDRAW))
            .orEmpty().associateBy { it.operationId }

        return items.map { movement ->
            val tx = movement.transaction
            val id = tx.operationId
            val trade = if (tx.type == AccountingTransactionType.TRADE || tx.type == AccountingTransactionType.FEE) trades[id] else null
            val swap = if (tx.type == AccountingTransactionType.SWAP) swaps[id] else null
            val funding = when (tx.type) {
                AccountingTransactionType.DEPOSIT -> deposits[id]
                AccountingTransactionType.WITHDRAW -> withdrawals[id]
                else -> null
            }
            movement.copy(detail = resolveMovementDetail(tx, trade, swap, funding))
        }
    }

    suspend fun summarize(filter: AccountingMovementFilter, bucket: SummaryBucket): List<AccountingMovementSummary> =
        movementReader.summarize(filter, bucket)

    private suspend fun findRaw(filter: AccountingMovementFilter, cursor: String?, pageSize: Int): AccountingMovementPage {
        val after = cursor?.takeIf { it.isNotBlank() }?.let { MovementCursor.decode(it) }
        // One extra row tells us whether another page exists.
        val rows = movementReader.findMovements(filter, after, pageSize + 1)
        val page = rows.take(pageSize)
        val nextCursor = if (rows.size > pageSize) {
            val last = page.last()
            MovementCursor(last.transaction.occurredAt, last.id!!).encode()
        } else null
        return AccountingMovementPage(page, nextCursor)
    }

    private suspend fun findOperations(
        filter: AccountingMovementFilter,
        cursor: String?,
        pageSize: Int
    ): AccountingMovementPage {
        require(cursor.isNullOrBlank()) { "cursor is only supported for view=RAW" }
        val events = accountingEventFeedService.findEvents(
            from = filter.from ?: OPERATION_FROM_FLOOR,
            to = filter.to ?: LocalDateTime.now(),
            limit = OPERATION_FEED_CAP
        )
        val matched = events.filter { filter.matches(it) }.sortedBy { it.occurredAt }
        return AccountingMovementPage(
            items = matched.take(pageSize).map {
                AccountingMovement(id = null, side = resolveMovementSide(it, filter.uuid), transaction = it)
            },
            nextCursor = null,
            truncated = events.size >= OPERATION_FEED_CAP || matched.size > pageSize
        )
    }
}
