package co.nilin.opex.eventlog.app.service

import co.nilin.opex.eventlog.core.accounting.*
import kotlinx.coroutines.runBlocking
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.time.LocalDateTime

class AccountingMovementQueryServiceTest {

    private val base = LocalDateTime.parse("2026-11-20T10:00:00")

    @Test
    fun `raw view pages through every row with a cursor and stops with a null cursor`() = runBlocking<Unit> {
        val rows = (1L..5L).map { stored(it, base.plusMinutes(it)) }
        val service = AccountingMovementQueryService(InMemoryMovementReader(rows), NoFeed)

        val seen = mutableListOf<Long>()
        var cursor: String? = null
        var pages = 0
        do {
            val page = service.find(AccountingMovementFilter(), MovementView.RAW, cursor, 2)
            seen += page.items.map { it.id!! }
            cursor = page.nextCursor
            pages++
        } while (cursor != null)

        assertThat(seen).containsExactly(1L, 2L, 3L, 4L, 5L)
        assertThat(pages).isEqualTo(3)
    }

    @Test
    fun `rows sharing the same timestamp are neither skipped nor repeated across pages`() = runBlocking<Unit> {
        val rows = (1L..4L).map { stored(it, base) }
        val service = AccountingMovementQueryService(InMemoryMovementReader(rows), NoFeed)

        val first = service.find(AccountingMovementFilter(), MovementView.RAW, null, 3)
        val second = service.find(AccountingMovementFilter(), MovementView.RAW, first.nextCursor, 3)

        assertThat(first.items.map { it.id } + second.items.map { it.id }).containsExactly(1L, 2L, 3L, 4L)
        assertThat(second.nextCursor).isNull()
    }

    @Test
    fun `page size is clamped`() = runBlocking<Unit> {
        val rows = (1L..3L).map { stored(it, base.plusMinutes(it)) }
        val service = AccountingMovementQueryService(InMemoryMovementReader(rows), NoFeed)

        assertThat(service.find(AccountingMovementFilter(), MovementView.RAW, null, 0).items).hasSize(1)
    }

    @Test
    fun `operation view filters the operation feed in memory and refuses a cursor`() = runBlocking<Unit> {
        val deposit = event("dep", base.plusMinutes(1), AccountingTransactionType.DEPOSIT, sender = "system", receiver = "u1")
        val referral = event("ref", base.plusMinutes(2), AccountingTransactionType.REFERRAL, sender = "system", receiver = "u2")
        val feed = object : AccountingEventFeedService {
            override suspend fun findEvents(from: LocalDateTime, to: LocalDateTime, limit: Int) = listOf(referral, deposit)
        }
        val service = AccountingMovementQueryService(InMemoryMovementReader(emptyList()), feed)

        val page = service.find(AccountingMovementFilter(uuid = "u1"), MovementView.OPERATION, null, null)

        assertThat(page.items.map { it.transaction.txId }).containsExactly("dep")
        assertThat(page.items.single().side).isEqualTo("IN")
        assertThat(page.items.single().id).isNull()
        assertThat(page.nextCursor).isNull()
        assertThatThrownBy {
            runBlocking { service.find(AccountingMovementFilter(), MovementView.OPERATION, "abc", null) }
        }.isInstanceOf(IllegalArgumentException::class.java)
    }

    @Test
    fun `cursor round-trips and rejects garbage`() {
        val cursor = MovementCursor(LocalDateTime.parse("2026-11-20T10:00:00.123456"), 42)
        assertThat(MovementCursor.decode(cursor.encode())).isEqualTo(cursor)
        assertThatThrownBy { MovementCursor.decode("not-a-cursor") }.isInstanceOf(IllegalArgumentException::class.java)
    }

    @Test
    fun `side is resolved from the requested user's point of view`() {
        val trade = event("t", base, AccountingTransactionType.TRADE, sender = "u1", receiver = "u2", storedSide = "OUT")
        assertThat(resolveMovementSide(trade, "u1")).isEqualTo("OUT")
        assertThat(resolveMovementSide(trade, "u2")).isEqualTo("IN")
        assertThat(resolveMovementSide(trade, null)).isEqualTo("OUT")
        val lock = event("l", base, AccountingTransactionType.ORDER_LOCK, sender = "u1", receiver = "u1")
        assertThat(resolveMovementSide(lock, "u1")).isEqualTo("INTERNAL")
    }

    @Test
    fun `empty filter matches everything and each filter narrows`() {
        val tx = event("t", base, AccountingTransactionType.TRADE, sender = "u1", receiver = "u2")
            .copy(asset = "USDT", senderWalletType = "EXCHANGE", receiverWalletType = "MAIN", transferCategory = "TRADE")
        assertThat(AccountingMovementFilter().matches(tx)).isTrue
        assertThat(AccountingMovementFilter(uuid = "u2", sides = setOf(MovementSide.IN)).matches(tx)).isTrue
        assertThat(AccountingMovementFilter(uuid = "u2", sides = setOf(MovementSide.OUT)).matches(tx)).isFalse
        assertThat(AccountingMovementFilter(uuid = "u3").matches(tx)).isFalse
        assertThat(AccountingMovementFilter(types = setOf(AccountingTransactionType.FEE)).matches(tx)).isFalse
        assertThat(AccountingMovementFilter(currencies = setOf("BTC")).matches(tx)).isFalse
        assertThat(AccountingMovementFilter(uuid = "u2", walletTypes = setOf("MAIN")).matches(tx)).isTrue
        assertThat(AccountingMovementFilter(uuid = "u2", walletTypes = setOf("EXCHANGE")).matches(tx)).isFalse
        val legalToSystem = tx.copy(senderOwnerLevel = "LEGAL", receiverOwnerLevel = "system")
        assertThat(AccountingMovementFilter(ownerLevels = setOf("LEGAL")).matches(legalToSystem)).isTrue
        assertThat(AccountingMovementFilter(ownerLevels = setOf("SYSTEM")).matches(legalToSystem)).isTrue
        assertThat(AccountingMovementFilter(ownerLevels = setOf("NATURAL")).matches(legalToSystem)).isFalse
        assertThat(AccountingMovementFilter(ownerLevels = setOf("NATURAL")).matches(tx)).isFalse
        // from is exclusive, to is inclusive.
        assertThat(AccountingMovementFilter(from = base.minusSeconds(1), to = base).matches(tx)).isTrue
        assertThat(AccountingMovementFilter(from = base, to = base.plusSeconds(1)).matches(tx)).isFalse
    }

    private fun stored(id: Long, at: LocalDateTime) =
        AccountingMovement(id, "OUT", event("tx-$id", at, AccountingTransactionType.TRADE, "u1", "u2"))

    private fun event(
        txId: String,
        at: LocalDateTime,
        type: AccountingTransactionType,
        sender: String,
        receiver: String,
        storedSide: String? = null
    ) = AccountingTransactionEvent(
        txId = txId, eventId = txId, userId = sender, type = type, symbol = "USDT", asset = "USDT",
        amount = BigDecimal.ONE, fee = null, source = "CORE_WALLET", referenceId = txId, side = storedSide,
        price = null, quantity = null, occurredAt = at, senderPartyId = sender, receiverPartyId = receiver
    )

    private object NoFeed : AccountingEventFeedService {
        override suspend fun findEvents(from: LocalDateTime, to: LocalDateTime, limit: Int) =
            emptyList<AccountingTransactionEvent>()
    }

    /** Mimics the SQL reader: filter, keyset after (occurredAt, id), ascending order, limit. */
    private class InMemoryMovementReader(private val rows: List<AccountingMovement>) : AccountingMovementReader {
        override suspend fun findMovements(filter: AccountingMovementFilter, after: MovementCursor?, limit: Int) =
            rows.filter { filter.matches(it.transaction) }
                .sortedWith(compareBy({ it.transaction.occurredAt }, { it.id }))
                .filter {
                    after == null || it.transaction.occurredAt > after.occurredAt ||
                        (it.transaction.occurredAt == after.occurredAt && it.id!! > after.id)
                }
                .take(limit)

        override suspend fun summarize(filter: AccountingMovementFilter, bucket: SummaryBucket) =
            emptyList<AccountingMovementSummary>()
    }
}
