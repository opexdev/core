package co.nilin.opex.eventlog.ports.postgres.impl

import co.nilin.opex.eventlog.core.accounting.*
import co.nilin.opex.eventlog.ports.postgres.dao.WalletStatementRepository
import kotlinx.coroutines.reactive.awaitFirst
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Component
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

@Component
class WalletStatementReaderImpl(
    private val repository: WalletStatementRepository,
    /** Time zone the stored LocalDateTime values were written in (the writing services' JVM zone). */
    @Value("\${app.accounting.stored-time-zone:UTC}") private val storedTimeZone: String = "UTC"
) : WalletStatementReader {

    override suspend fun dailyBalances(query: WalletStatementQuery): List<WalletDailyBalance> =
        repository.findDailyBalances(
            fromDay = query.fromDay,
            toDay = query.toDay,
            until = storedStartOf(query.toDay.plusDays(1), query.zone),
            uuid = query.uuid,
            walletId = query.walletId,
            walletTypes = query.walletTypes.toArrayOrNull(),
            currencies = query.currencies.toArrayOrNull(),
            ownerLevels = query.ownerLevels.toArrayOrNull(),
            ownerKinds = query.ownerKinds.map { it.name }.toArrayOrNull(),
            storedZone = storedTimeZone,
            zone = query.zone.id,
            limit = query.limit,
            offset = query.offset
        ).map {
            WalletDailyBalance(
                day = it.day,
                walletId = it.walletId,
                walletType = it.walletType,
                uuid = it.uuid,
                ownerLevel = it.ownerLevel,
                ownerKind = OwnerKind.valueOf(it.ownerKind),
                currency = it.currency,
                openingBalance = it.openingBalance,
                totalIn = it.totalIn,
                totalOut = it.totalOut,
                closingBalance = it.closingBalance,
                movements = it.movements
            )
        }.collectList().awaitFirst()

    override suspend fun dailyTotals(query: WalletStatementQuery): List<WalletDailyTotal> =
        repository.findDailyTotals(
            fromDay = query.fromDay,
            toDay = query.toDay,
            until = storedStartOf(query.toDay.plusDays(1), query.zone),
            uuid = query.uuid,
            walletId = query.walletId,
            walletTypes = query.walletTypes.toArrayOrNull(),
            currencies = query.currencies.toArrayOrNull(),
            ownerLevels = query.ownerLevels.toArrayOrNull(),
            ownerKinds = query.ownerKinds.map { it.name }.toArrayOrNull(),
            storedZone = storedTimeZone,
            zone = query.zone.id
        ).map {
            WalletDailyTotal(
                day = it.day,
                ownerKind = OwnerKind.valueOf(it.ownerKind),
                currency = it.currency,
                wallets = it.wallets,
                openingBalance = it.openingBalance,
                totalIn = it.totalIn,
                totalOut = it.totalOut,
                closingBalance = it.closingBalance,
                movements = it.movements
            )
        }.collectList().awaitFirst()

    override suspend fun movements(
        query: WalletStatementQuery,
        types: Set<AccountingTransactionType>
    ): List<WalletMovement> =
        repository.findMovements(
            since = storedStartOf(query.fromDay, query.zone),
            until = storedStartOf(query.toDay.plusDays(1), query.zone),
            uuid = query.uuid,
            walletId = query.walletId,
            walletTypes = query.walletTypes.toArrayOrNull(),
            currencies = query.currencies.toArrayOrNull(),
            ownerLevels = query.ownerLevels.toArrayOrNull(),
            ownerKinds = query.ownerKinds.map { it.name }.toArrayOrNull(),
            types = types.map { it.name }.toArrayOrNull(),
            limit = query.limit,
            offset = query.offset
        ).map {
            WalletMovement(
                txId = it.txId,
                occurredAt = it.occurredAt,
                type = it.type,
                transferCategory = it.transferCategory,
                transferMethod = it.transferMethod,
                operationId = it.operationId,
                reference = it.reference,
                walletId = it.walletId,
                walletType = it.walletType,
                uuid = it.uuid,
                ownerLevel = it.ownerLevel,
                ownerKind = OwnerKind.valueOf(it.ownerKind),
                currency = it.currency,
                amountIn = it.amountIn,
                amountOut = it.amountOut,
                balanceBefore = it.balanceBefore,
                balanceAfter = it.balanceAfter,
                counterpartyUuid = it.counterpartyUuid,
                counterpartyWalletType = it.counterpartyWalletType,
                counterpartyKind = it.counterpartyKind?.let { kind -> OwnerKind.valueOf(kind) }
            )
        }.collectList().awaitFirst()

    /** Midnight of [day] in [zone], as the stored LocalDateTime. */
    private fun storedStartOf(day: LocalDate, zone: ZoneId): LocalDateTime =
        day.atStartOfDay(zone).withZoneSameInstant(ZoneId.of(storedTimeZone)).toLocalDateTime()
}
