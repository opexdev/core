package co.nilin.opex.eventlog.ports.postgres.impl

import co.nilin.opex.eventlog.core.accounting.AccountingTransactionEvent
import co.nilin.opex.eventlog.core.accounting.AccountingTransactionType
import co.nilin.opex.eventlog.core.accounting.OwnerKind
import co.nilin.opex.eventlog.core.accounting.WalletDailyBalance
import co.nilin.opex.eventlog.core.accounting.WalletStatementQuery
import co.nilin.opex.eventlog.ports.postgres.config.PostgresConfig
import kotlinx.coroutines.runBlocking
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.autoconfigure.ImportAutoConfiguration
import org.springframework.boot.autoconfigure.data.r2dbc.R2dbcDataAutoConfiguration
import org.springframework.boot.autoconfigure.data.r2dbc.R2dbcRepositoriesAutoConfiguration
import org.springframework.boot.autoconfigure.r2dbc.R2dbcAutoConfiguration
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.testcontainers.containers.PostgreSQLContainer
import org.testcontainers.junit.jupiter.Container
import org.testcontainers.junit.jupiter.Testcontainers
import java.math.BigDecimal
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(
    classes = [PostgresConfig::class, AccountingTransactionLogPersister::class, WalletStatementReaderImpl::class]
)
@ImportAutoConfiguration(
    R2dbcAutoConfiguration::class, R2dbcDataAutoConfiguration::class, R2dbcRepositoriesAutoConfiguration::class
)
class WalletStatementReaderIT {

    @Autowired
    private lateinit var writer: AccountingTransactionLogPersister

    @Autowired
    private lateinit var reader: WalletStatementReaderImpl

    private val tehran = ZoneId.of("Asia/Tehran")
    private val day1 = LocalDate.parse("2026-11-20")

    @Test
    fun `daily balances carry over quiet days and movements explain each day`() = runBlocking<Unit> {
        // 20:29 UTC is still day 1 in Tehran (+03:30), 20:31 UTC is already day 2.
        saveWithSchemaRetry(transfer("s1", "2026-11-20T10:00:00", "admin" to "1", "u1" to "2", "100", "1000" to "900", "0" to "100"))
        writer.save(transfer("s2", "2026-11-20T20:29:00", "admin" to "1", "u1" to "2", "50", "900" to "850", "100" to "150"))
        writer.save(transfer("s3", "2026-11-20T20:31:00", "u1" to "2", "u1" to "3", "30", "150" to "120", "0" to "30", "ORDER_CREATE", "EXCHANGE"))
        // Day 4: the customer's money goes back to the admin; 5 more had appeared without a recorded transfer.
        writer.save(transfer("s4", "2026-11-23T08:00:00", "u1" to "2", "admin" to "1", "20", "125" to "105", "850" to "870", "WITHDRAW_MANUALLY"))

        val main = daily(uuid = "u1", walletTypes = setOf("MAIN"))
        assertThat(main.map { it.day }).containsExactly(day1, day1.plusDays(1), day1.plusDays(2), day1.plusDays(3), day1.plusDays(4))
        assertDay(main[0], "0", "150", "0", "150", 2)
        assertDay(main[1], "150", "0", "30", "120", 1)
        assertDay(main[2], "120", "0", "0", "120", 0)
        // Opening is yesterday's closing, so the unexplained 5 shows up as opening + in - out <> closing.
        assertDay(main[3], "120", "0", "20", "105", 1)
        assertDay(main[4], "105", "0", "0", "105", 0)

        // A wallet has no row before its first movement; a range that starts later still knows the balance.
        assertThat(daily(walletId = "3").first().day).isEqualTo(day1.plusDays(1))
        assertDay(daily(from = day1.plusDays(2), to = day1.plusDays(2), walletId = "2").single(), "120", "0", "0", "120", 0)

        // The admin's recorded level is NATURAL like the customer's, but the manual transfers tell them apart.
        val kinds = daily().associate { it.uuid to it.ownerKind }
        assertThat(kinds).isEqualTo(mapOf("admin" to OwnerKind.ADMIN, "u1" to OwnerKind.CUSTOMER))
        assertThat(daily(kinds = setOf(OwnerKind.ADMIN)).map { it.walletId }.distinct()).containsExactly("1")
        assertThat(reader.dailyBalances(query().copy(limit = 2, offset = 13))).hasSize(1)

        // Totals are the daily rows added up: on day 2 only the customer's own two wallets moved.
        val totals = reader.dailyTotals(query()).associateBy { it.day to it.ownerKind }
        assertThat(totals).hasSize(10)
        with(totals.getValue(day1.plusDays(1) to OwnerKind.CUSTOMER)) {
            assertThat(wallets).isEqualTo(2)
            assertThat(openingBalance).isEqualByComparingTo("150")
            assertThat(totalIn).isEqualByComparingTo("30")
            assertThat(totalOut).isEqualByComparingTo("30")
            assertThat(closingBalance).isEqualByComparingTo("150")
        }
        with(totals.getValue(day1.plusDays(4) to OwnerKind.ADMIN)) {
            assertThat(closingBalance).isEqualByComparingTo("870")
            assertThat(movements).isEqualTo(0)
        }

        val moves = reader.movements(query().copy(walletId = "2"))
        assertThat(moves.map { it.txId }).containsExactly("s1", "s2", "s3", "s4")
        assertThat(moves.map { it.counterpartyKind })
            .containsExactly(OwnerKind.ADMIN, OwnerKind.ADMIN, OwnerKind.CUSTOMER, OwnerKind.ADMIN)
        assertThat(moves[0].reference).isEqualTo("ref-s1")
        assertThat(moves[0].operationId).isEqualTo("op-s1")
        assertThat(moves[3].amountOut).isEqualByComparingTo("20")
        assertThat(moves[3].balanceAfter).isEqualByComparingTo("105")
        // One day holds exactly the movements its daily row counts.
        assertThat(reader.movements(query(day1, day1).copy(walletId = "2"))).hasSize(2)
        // Every transfer is seen from both wallets.
        assertThat(reader.movements(query())).hasSize(8)
        assertThat(reader.movements(query(), setOf(AccountingTransactionType.FEE))).isEmpty()
    }

    private fun query(from: LocalDate = day1, to: LocalDate = day1.plusDays(4)) =
        WalletStatementQuery(from, to, tehran, limit = 100)

    private suspend fun daily(
        from: LocalDate = day1, to: LocalDate = day1.plusDays(4), uuid: String? = null, walletId: String? = null,
        walletTypes: Set<String> = emptySet(), kinds: Set<OwnerKind> = emptySet()
    ) = reader.dailyBalances(
        query(from, to).copy(uuid = uuid, walletId = walletId, walletTypes = walletTypes, ownerKinds = kinds)
    )

    private fun assertDay(b: WalletDailyBalance, opening: String, totalIn: String, totalOut: String, closing: String, movements: Long) {
        assertThat(b.openingBalance).isEqualByComparingTo(opening)
        assertThat(b.totalIn).isEqualByComparingTo(totalIn)
        assertThat(b.totalOut).isEqualByComparingTo(totalOut)
        assertThat(b.closingBalance).isEqualByComparingTo(closing)
        assertThat(b.movements).isEqualTo(movements)
    }

    private suspend fun saveWithSchemaRetry(event: AccountingTransactionEvent) {
        var lastError: Throwable? = null
        repeat(30) {
            try {
                writer.save(event); return
            } catch (ex: Throwable) {
                lastError = ex
                Thread.sleep(200)
            }
        }
        throw IllegalStateException("Failed to persist event after retries", lastError)
    }

    /** [sender] and [receiver]: uuid to wallet id. [senderBalance] and [receiverBalance]: before to after. */
    private fun transfer(
        txId: String, at: String, sender: Pair<String, String>, receiver: Pair<String, String>, amount: String,
        senderBalance: Pair<String, String>, receiverBalance: Pair<String, String>, category: String = "DEPOSIT_MANUALLY",
        receiverWalletType: String = "MAIN"
    ) = AccountingTransactionEvent(
        txId = txId, eventId = "wallet-transfer:$txId", userId = sender.first, type = AccountingTransactionType.DEPOSIT,
        symbol = "USDT", asset = "USDT", amount = BigDecimal(amount), fee = null, source = "CORE_WALLET",
        referenceId = txId, side = null, price = null, quantity = null, occurredAt = LocalDateTime.parse(at),
        transferCategory = category, operationId = "op-$txId", businessReference = "ref-$txId", senderPartyId = sender.first, receiverPartyId = receiver.first,
        senderWalletId = sender.second, receiverWalletId = receiver.second,
        senderWalletType = "MAIN", receiverWalletType = receiverWalletType,
        senderOwnerLevel = "NATURAL", receiverOwnerLevel = "NATURAL",
        destinationAsset = "USDT", destinationAmount = BigDecimal(amount),
        senderBalanceBefore = BigDecimal(senderBalance.first), senderBalanceAfter = BigDecimal(senderBalance.second),
        receiverBalanceBefore = BigDecimal(receiverBalance.first), receiverBalanceAfter = BigDecimal(receiverBalance.second)
    )

    companion object {
        @Container
        @JvmField
        val postgres = PostgreSQLContainer<Nothing>("postgres:15-alpine").apply {
            withDatabaseName("eventlog_statement_test")
            withUsername("postgres")
            withPassword("postgres")
        }

        @JvmStatic
        @DynamicPropertySource
        fun registerDatasourceProperties(registry: DynamicPropertyRegistry) {
            registry.add("spring.r2dbc.url") {
                "r2dbc:postgresql://${postgres.host}:${postgres.firstMappedPort}/${postgres.databaseName}"
            }
            registry.add("spring.r2dbc.username") { postgres.username }
            registry.add("spring.r2dbc.password") { postgres.password }
        }
    }
}
