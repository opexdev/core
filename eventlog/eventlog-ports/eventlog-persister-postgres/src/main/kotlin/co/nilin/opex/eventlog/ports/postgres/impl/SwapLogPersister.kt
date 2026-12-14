package co.nilin.opex.eventlog.ports.postgres.impl

import co.nilin.opex.eventlog.core.swap.*
import co.nilin.opex.eventlog.ports.postgres.dao.SwapRepository
import co.nilin.opex.eventlog.ports.postgres.model.SwapModel
import kotlinx.coroutines.reactive.awaitFirst
import kotlinx.coroutines.reactive.awaitFirstOrNull
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.data.domain.PageRequest
import co.nilin.opex.eventlog.core.accounting.SummaryBucket
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Component
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit

@Component
class SwapLogPersister(
    private val repository: SwapRepository,
    /** Time zone the stored LocalDateTime values were written in (the writing services' JVM zone). */
    @Value("\${app.accounting.stored-time-zone:UTC}") private val storedTimeZone: String = "UTC"
) : SwapLogWriter, SwapLogReader, SwapQueryReader {

    override suspend fun summarize(query: SwapQuery, bucket: SummaryBucket): List<SwapSummary> =
        repository.summarizeSwaps(
            from = query.from,
            to = query.to,
            uuid = query.uuid,
            currencies = query.currencies.toArrayOrNull(),
            ownerLevels = query.ownerLevels.toArrayOrNull(),
            interval = bucket.interval?.sqlUnit,
            storedZone = storedTimeZone,
            zone = bucket.zone.id
        ).map {
            SwapSummary(
                period = it.period,
                ownerLevel = it.ownerLevel,
                sourceCurrency = it.sourceCurrency,
                destCurrency = it.destCurrency,
                swapCount = it.swapCount,
                totalSourceAmount = it.totalSourceAmount,
                totalDestAmount = it.totalDestAmount
            )
        }.collectList().awaitFirst()

    override suspend fun findByTxIds(txIds: Collection<String>): List<SwapRecord> =
        if (txIds.isEmpty()) emptyList()
        else repository.findByTxIdIn(txIds.toSet()).map { it.toCore() }.collectList().awaitFirst()

    override suspend fun marketPrices(txIds: Collection<String>): Map<String, SwapMarketPrice> =
        if (txIds.isEmpty()) emptyMap()
        else repository.findMarketPrices(txIds.toSet().toTypedArray()).collectList().awaitFirst()
            .associate { it.txId to SwapMarketPrice(it.baseAsset, it.quoteAsset, it.matchedPrice, it.tradeDateTime) }

    override suspend fun find(query: SwapQuery): List<SwapRecord> =
        repository.findSwaps(
            from = query.from,
            to = query.to,
            uuid = query.uuid,
            currencies = query.currencies.toArrayOrNull(),
            ownerLevels = query.ownerLevels.toArrayOrNull(),
            ascendingByTime = query.ascendingByTime,
            limit = query.limit,
            offset = query.offset
        ).map { it.toCore() }.collectList().awaitFirst()

    override suspend fun save(swap: SwapRecord, topic: String, partition: Int, offset: Long): SwapRecord {
        val normalized = swap.canonical()
        val model = SwapModel(
            uuid = normalized.uuid,
            txId = normalized.txId,
            sourceAsset = normalized.sourceAsset,
            sourceAmount = normalized.sourceAmount,
            destAsset = normalized.destAsset,
            destAmount = normalized.destAmount,
            sourceTransactionId = normalized.sourceTransactionId,
            destinationTransactionId = normalized.destinationTransactionId,
            sourceReference = normalized.sourceReference,
            destinationReference = normalized.destinationReference,
            systemPartyId = normalized.systemPartyId,
            receiverPartyId = normalized.receiverPartyId,
            sourceSenderWalletId = normalized.sourceSenderWalletId,
            sourceReceiverWalletId = normalized.sourceReceiverWalletId,
            destinationSenderWalletId = normalized.destinationSenderWalletId,
            destinationReceiverWalletId = normalized.destinationReceiverWalletId,
            sourceSenderWalletType = normalized.sourceSenderWalletType,
            sourceReceiverWalletType = normalized.sourceReceiverWalletType,
            destinationSenderWalletType = normalized.destinationSenderWalletType,
            destinationReceiverWalletType = normalized.destinationReceiverWalletType,
            reservationId = normalized.reservationId,
            reservationReference = normalized.reservationReference,
            quotedRate = normalized.quotedRate,
            quotedAt = normalized.quotedAt,
            quoteExpiresAt = normalized.quoteExpiresAt,
            transferCategory = normalized.transferCategory,
            reservedBy = normalized.reservedBy,
            executedBy = normalized.executedBy,
            description = normalized.description,
            status = normalized.status,
            createDate = normalized.createDate,
            sourceTopic = topic, sourcePartition = partition, sourceOffset = offset,
            capturedAt = LocalDateTime.now()
        )
        return try {
            repository.save(model).awaitFirst().toCore()
        } catch (ex: DataIntegrityViolationException) {
            val existing = repository.findByTxId(normalized.txId).awaitFirstOrNull()
                ?: repository.findBySourceTopicAndSourcePartitionAndSourceOffset(topic, partition, offset).awaitFirstOrNull()
                ?: throw ex
            check(existing.toCore().canonical() == normalized) { "Conflicting swap operation: " + normalized.txId }
            existing.toCore()
        }
    }

    override suspend fun findBetween(from: LocalDateTime, to: LocalDateTime, limit: Int): List<SwapRecord> {
        require(!to.isBefore(from)) { "to must be greater than or equal to from" }
        return repository.findByCreateDateBetweenOrderByCreateDateDesc(from, to, PageRequest.of(0, limit.coerceIn(1, 10_000)))
            .map { it.toCore() }.collectList().awaitFirst()
    }

    private fun SwapModel.toCore() = SwapRecord(
        uuid = uuid,
        txId = txId,
        sourceAsset = sourceAsset,
        sourceAmount = sourceAmount,
        destAsset = destAsset,
        destAmount = destAmount,
        sourceTransactionId = sourceTransactionId,
        destinationTransactionId = destinationTransactionId,
        sourceReference = sourceReference,
        destinationReference = destinationReference,
        systemPartyId = systemPartyId,
        receiverPartyId = receiverPartyId,
        sourceSenderWalletId = sourceSenderWalletId,
        sourceReceiverWalletId = sourceReceiverWalletId,
        destinationSenderWalletId = destinationSenderWalletId,
        destinationReceiverWalletId = destinationReceiverWalletId,
        sourceSenderWalletType = sourceSenderWalletType,
        sourceReceiverWalletType = sourceReceiverWalletType,
        destinationSenderWalletType = destinationSenderWalletType,
        destinationReceiverWalletType = destinationReceiverWalletType,
        reservationId = reservationId,
        reservationReference = reservationReference,
        quotedRate = quotedRate,
        quotedAt = quotedAt,
        quoteExpiresAt = quoteExpiresAt,
        transferCategory = transferCategory,
        reservedBy = reservedBy,
        executedBy = executedBy,
        description = description,
        status = status,
        createDate = createDate
    )

    private fun SwapRecord.canonical() = copy(
        sourceAmount = sourceAmount.stripTrailingZeros(),
        destAmount = destAmount.stripTrailingZeros(),
        quotedRate = quotedRate?.stripTrailingZeros(),
        quotedAt = quotedAt?.truncatedTo(ChronoUnit.MICROS),
        quoteExpiresAt = quoteExpiresAt?.truncatedTo(ChronoUnit.MICROS),
        createDate = createDate.truncatedTo(ChronoUnit.MICROS)
    )
}
