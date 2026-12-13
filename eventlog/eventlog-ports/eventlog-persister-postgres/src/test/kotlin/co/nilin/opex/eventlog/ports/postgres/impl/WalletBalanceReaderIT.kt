package co.nilin.opex.eventlog.ports.postgres.impl

import co.nilin.opex.eventlog.core.accounting.AccountingTransactionEvent
import co.nilin.opex.eventlog.core.accounting.AccountingTransactionType
import co.nilin.opex.eventlog.core.accounting.WalletBalance
import co.nilin.opex.eventlog.core.accounting.WalletBalanceQuery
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
import java.time.LocalDateTime

@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(
    classes = [PostgresConfig::class, AccountingTransactionLogPersister::class, WalletBalanceReaderImpl::class]
)
@ImportAutoConfiguration(
    R2dbcAutoConfiguration::class, R2dbcDataAutoConfiguration::class, R2dbcRepositoriesAutoConfiguration::class
)
class WalletBalanceReaderIT {

    @Autowired
    private lateinit var writer: AccountingTransactionLogPersister

    @Autowired
    private lateinit var reader: WalletBalanceReaderImpl

    private val base = LocalDateTime.parse("2026-11-20T10:00:00")

    @Test
    fun `balances reconcile per wallet for any period`() = runBlocking<Unit> {
        // The admin starts with 1000 that no movement explains, pays 100 to u1, then 50 more; u1 locks 30 for an order.
        saveWithSchemaRetry(transfer("b1", 1, "admin" to "1", "u1" to "2", "100", "1000" to "900", "0" to "100"))
        writer.save(transfer("b2", 2, "admin" to "1", "u1" to "2", "50", "900" to "850", "100" to "150"))
        writer.save(transfer("b3", 3, "u1" to "2", "u1" to "3", "30", "150" to "120", "0" to "30", "EXCHANGE"))
        // The admin pays itself: same wallet on both sides.
        writer.save(transfer("b4", 4, "admin" to "1", "admin" to "1", "5", "850" to "850", "850" to "850"))

        // Whole history: the unexplained 1000 is the admin's opening balance.
        val all = find()
        assertBalance(all.getValue("1"), "1000", "5", "155", "850")
        assertBalance(all.getValue("2"), "0", "150", "30", "120")
        assertBalance(all.getValue("3"), "0", "30", "0", "30")
        all.values.forEach {
            assertThat(it.openingBalance + it.totalIn - it.totalOut).isEqualByComparingTo(it.closingBalance)
        }

        // From is exclusive, to is inclusive; wallet 3 had not moved yet.
        val middle = find(from = base.plusMinutes(1), to = base.plusMinutes(2))
        assertBalance(middle.getValue("1"), "900", "0", "50", "850")
        assertBalance(middle.getValue("2"), "100", "50", "0", "150")
        assertThat(middle).doesNotContainKey("3")

        // A wallet that did not move in the period keeps its balance.
        val later = find(from = base.plusHours(1))
        assertBalance(later.getValue("2"), "120", "0", "0", "120")

        assertThat(find(uuid = "u1").keys).containsExactlyInAnyOrder("2", "3")
        assertThat(find(currencies = setOf("BTC"))).isEmpty()
        assertThat(reader.find(WalletBalanceQuery(limit = 2, offset = 2))).hasSize(1)
    }

    private suspend fun find(
        from: LocalDateTime? = null, to: LocalDateTime? = null, uuid: String? = null, currencies: Set<String> = emptySet()
    ) = reader.find(WalletBalanceQuery(from, to, uuid, currencies, limit = 100)).associateBy { it.walletId }

    private fun assertBalance(b: WalletBalance, opening: String, totalIn: String, totalOut: String, closing: String) {
        assertThat(b.openingBalance).isEqualByComparingTo(opening)
        assertThat(b.totalIn).isEqualByComparingTo(totalIn)
        assertThat(b.totalOut).isEqualByComparingTo(totalOut)
        assertThat(b.closingBalance).isEqualByComparingTo(closing)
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
        txId: String, minute: Long, sender: Pair<String, String>, receiver: Pair<String, String>, amount: String,
        senderBalance: Pair<String, String>, receiverBalance: Pair<String, String>, receiverWalletType: String = "MAIN"
    ) = AccountingTransactionEvent(
        txId = txId, eventId = "wallet-transfer:$txId", userId = sender.first, type = AccountingTransactionType.DEPOSIT,
        symbol = "USDT", asset = "USDT", amount = BigDecimal(amount), fee = null, source = "CORE_WALLET",
        referenceId = txId, side = null, price = null, quantity = null, occurredAt = base.plusMinutes(minute),
        transferCategory = "DEPOSIT", senderPartyId = sender.first, receiverPartyId = receiver.first,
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
            withDatabaseName("eventlog_balance_test")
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
