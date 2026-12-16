package co.nilin.opex.eventlog.ports.postgres.impl

import co.nilin.opex.eventlog.core.accounting.OwnerKind
import co.nilin.opex.eventlog.core.accounting.WalletBalance
import co.nilin.opex.eventlog.core.accounting.WalletBalanceQuery
import co.nilin.opex.eventlog.core.accounting.WalletBalanceReader
import co.nilin.opex.eventlog.ports.postgres.dao.AccountingTransactionRepository
import kotlinx.coroutines.reactive.awaitFirst
import org.springframework.stereotype.Component

@Component
class WalletBalanceReaderImpl(private val repository: AccountingTransactionRepository) : WalletBalanceReader {

    override suspend fun find(query: WalletBalanceQuery): List<WalletBalance> =
        repository.findBalances(
            from = query.from,
            to = query.to,
            uuid = query.uuid,
            currencies = query.currencies.toArrayOrNull(),
            ownerLevels = query.ownerLevels.toArrayOrNull(),
            limit = query.limit,
            offset = query.offset
        ).map {
            WalletBalance(
                walletId = it.walletId,
                walletType = it.walletType,
                uuid = it.uuid,
                ownerLevel = it.ownerLevel,
                ownerKind = OwnerKind.valueOf(it.ownerKind),
                currency = it.currency,
                openingBalance = it.openingBalance,
                totalIn = it.totalIn,
                totalOut = it.totalOut,
                closingBalance = it.closingBalance
            )
        }.collectList().awaitFirst()
}
