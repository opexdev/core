package co.nilin.opex.eventlog.ports.postgres.impl

import co.nilin.opex.eventlog.core.accounting.*
import co.nilin.opex.eventlog.ports.postgres.dao.AccountingTransactionRepository
import kotlinx.coroutines.reactive.awaitFirst
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Component

@Component
class AccountingMovementPersister(
    private val repository: AccountingTransactionRepository,
    private val transactionLogPersister: AccountingTransactionLogPersister,
    /** Time zone the stored LocalDateTime values were written in (the writing services' JVM zone). */
    @Value("\${app.accounting.stored-time-zone:UTC}") private val storedTimeZone: String = "UTC"
) : AccountingMovementReader {

    override suspend fun findMovements(
        filter: AccountingMovementFilter,
        after: MovementCursor?,
        limit: Int
    ): List<AccountingMovement> = repository.findMovements(
        from = filter.from,
        to = filter.to,
        uuid = filter.uuid,
        sides = filter.sides.map { it.name }.toArrayOrNull(),
        types = filter.types.map { it.name }.toArrayOrNull(),
        transferCategories = filter.transferCategories.toArrayOrNull(),
        currencies = filter.currencies.toArrayOrNull(),
        walletTypes = filter.walletTypes.toArrayOrNull(),
        ownerLevels = filter.ownerLevels.toArrayOrNull(),
        operationId = filter.operationId,
        source = filter.source,
        afterAt = after?.occurredAt,
        afterId = after?.id,
        limit = limit
    ).map { model ->
        val tx = transactionLogPersister.toCoreEvent(model)
        AccountingMovement(id = model.id, side = resolveMovementSide(tx, filter.uuid), transaction = tx)
    }.collectList().awaitFirst()

    override suspend fun summarize(
        filter: AccountingMovementFilter,
        bucket: SummaryBucket
    ): List<AccountingMovementSummary> =
        repository.summarizeMovements(
            from = filter.from,
            to = filter.to,
            uuid = filter.uuid,
            sides = filter.sides.map { it.name }.toArrayOrNull(),
            types = filter.types.map { it.name }.toArrayOrNull(),
            transferCategories = filter.transferCategories.toArrayOrNull(),
            currencies = filter.currencies.toArrayOrNull(),
            walletTypes = filter.walletTypes.toArrayOrNull(),
            ownerLevels = filter.ownerLevels.toArrayOrNull(),
            operationId = filter.operationId,
            source = filter.source,
            interval = bucket.interval?.sqlUnit,
            storedZone = storedTimeZone,
            zone = bucket.zone.id
        ).map {
            AccountingMovementSummary(
                period = it.period,
                currency = it.currency,
                type = it.type,
                side = it.side,
                senderOwnerLevel = it.senderOwnerLevel,
                receiverOwnerLevel = it.receiverOwnerLevel,
                count = it.movementCount,
                totalAmount = it.totalAmount
            )
        }.collectList().awaitFirst()
}
