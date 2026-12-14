package co.nilin.opex.eventlog.ports.postgres.impl

import co.nilin.opex.eventlog.core.accounting.*
import co.nilin.opex.eventlog.ports.postgres.config.PostgresConfig
import co.nilin.opex.eventlog.ports.postgres.dao.OwnerLevelRepository
import kotlinx.coroutines.reactive.awaitFirst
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
import java.time.ZoneId

@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(
    classes = [PostgresConfig::class, AccountingTransactionLogPersister::class, AccountingMovementPersister::class]
)
@ImportAutoConfiguration(
    R2dbcAutoConfiguration::class, R2dbcDataAutoConfiguration::class, R2dbcRepositoriesAutoConfiguration::class
)
class AccountingMovementPersisterIT {

    @Autowired
    private lateinit var writer: AccountingTransactionLogPersister

    @Autowired
    private lateinit var reader: AccountingMovementPersister

    @Autowired
    private lateinit var ownerLevels: OwnerLevelRepository

    private val base = LocalDateTime.parse("2026-11-20T10:00:00")

    @Test
    fun `filters, keyset paging and summary work against postgres`() = runBlocking<Unit> {
        saveWithSchemaRetry(movement("m1", base, AccountingTransactionType.TRADE, "u1", "u2", "10"))
        writer.save(movement("m2", base, AccountingTransactionType.FEE, "u1", "system", "1"))
        writer.save(movement("m3", base.plusMinutes(1), AccountingTransactionType.ORDER_LOCK, "u1", "u1", "5"))
        writer.save(movement("m4", base.plusMinutes(2), AccountingTransactionType.NO_CATEGORY, "u3", "u4", "7"))

        // No filters: everything, in (occurredAt, id) order.
        val all = reader.findMovements(AccountingMovementFilter(), null, 100)
        assertThat(all.map { it.transaction.txId }).containsExactly("m1", "m2", "m3", "m4")

        // Paging over rows with the same timestamp.
        val first = reader.findMovements(AccountingMovementFilter(), null, 1)
        val cursor = MovementCursor(first.single().transaction.occurredAt, first.single().id!!)
        val rest = reader.findMovements(AccountingMovementFilter(), cursor, 100)
        assertThat(rest.map { it.transaction.txId }).containsExactly("m2", "m3", "m4")

        // User + side relative to that user.
        val u2In = reader.findMovements(AccountingMovementFilter(uuid = "u2", sides = setOf(MovementSide.IN)), null, 100)
        assertThat(u2In.map { it.transaction.txId }).containsExactly("m1")
        assertThat(u2In.single().side).isEqualTo("IN")
        val u1Out = reader.findMovements(AccountingMovementFilter(uuid = "u1", sides = setOf(MovementSide.OUT)), null, 100)
        assertThat(u1Out.map { it.transaction.txId }).containsExactly("m1", "m2")
        val u1Internal = reader.findMovements(
            AccountingMovementFilter(uuid = "u1", sides = setOf(MovementSide.INTERNAL)), null, 100
        )
        assertThat(u1Internal.map { it.transaction.txId }).containsExactly("m3")

        // Types and time range (from exclusive, to inclusive).
        val typed = reader.findMovements(
            AccountingMovementFilter(types = setOf(AccountingTransactionType.NO_CATEGORY, AccountingTransactionType.FEE)),
            null, 100
        )
        assertThat(typed.map { it.transaction.txId }).containsExactly("m2", "m4")
        val window = reader.findMovements(AccountingMovementFilter(from = base, to = base.plusMinutes(1)), null, 100)
        assertThat(window.map { it.transaction.txId }).containsExactly("m3")

        // Array filters: currencies, wallet types (the user's own wallet), categories, source.
        assertThat(reader.findMovements(AccountingMovementFilter(currencies = setOf("BTC")), null, 100)).isEmpty()
        assertThat(reader.findMovements(AccountingMovementFilter(currencies = setOf("USDT")), null, 100)).hasSize(4)
        assertThat(
            reader.findMovements(AccountingMovementFilter(uuid = "u1", walletTypes = setOf("EXCHANGE")), null, 100)
        ).isEmpty()
        assertThat(
            reader.findMovements(AccountingMovementFilter(uuid = "u1", walletTypes = setOf("MAIN")), null, 100)
                .map { it.transaction.txId }
        ).containsExactly("m1", "m2", "m3")
        assertThat(
            reader.findMovements(AccountingMovementFilter(transferCategories = setOf("ORDER_LOCK")), null, 100)
                .map { it.transaction.txId }
        ).containsExactly("m3")
        assertThat(reader.findMovements(AccountingMovementFilter(source = "OTHER"), null, 100)).isEmpty()
        // Owner level of either party, case-insensitive ("system" is stored lower case by the wallet).
        assertThat(
            reader.findMovements(AccountingMovementFilter(ownerLevels = setOf("SYSTEM")), null, 100)
                .map { it.transaction.txId }
        ).containsExactly("m2")
        assertThat(
            reader.findMovements(AccountingMovementFilter(ownerLevels = setOf("LEGAL")), null, 100)
                .map { it.transaction.txId }
        ).containsExactly("m4")

        // Summary for one user.
        val summary = reader.summarize(AccountingMovementFilter(uuid = "u1"), SummaryBucket())
        assertThat(summary.map { it.period }).containsOnlyNulls()
        val tradeOut = summary.single { it.type == "TRADE" }
        assertThat(tradeOut.side).isEqualTo("OUT")
        assertThat(tradeOut.count).isEqualTo(1)
        assertThat(tradeOut.totalAmount).isEqualByComparingTo("10")
        assertThat(summary.map { it.type }).containsExactlyInAnyOrder("TRADE", "FEE", "ORDER_LOCK")
        assertThat(summary.single { it.type == "FEE" }.receiverOwnerLevel).isEqualTo("SYSTEM")
        assertThat(tradeOut.senderOwnerLevel).isEqualTo("NATURAL")

        // Saving movements fills the owner-level directory used by swap, trade and funding queries.
        val directory = ownerLevels.findAll().collectList().awaitFirst().associate { it.uuid to it.level }
        assertThat(directory).containsEntry("u1", "NATURAL").containsEntry("system", "system").containsEntry("u3", "LEGAL")
        // An older movement does not overwrite a newer level.
        writer.save(
            movement("m5", base.minusDays(1), AccountingTransactionType.TRADE, "u3", "u4", "1")
                .copy(senderOwnerLevel = "NATURAL")
        )
        assertThat(ownerLevels.findById("u3").awaitFirst().level).isEqualTo("LEGAL")

        // Two buckets each: m5 above is one day older than the other movements.
        // Stored times are UTC (default stored zone); 10:00 UTC is 13:30 in Tehran, same day.
        val daily = reader.summarize(AccountingMovementFilter(), SummaryBucket(SummaryInterval.DAY, ZoneId.of("Asia/Tehran")))
        assertThat(daily.map { it.period }.distinct()).containsExactly(
            LocalDateTime.parse("2026-11-19T00:00:00"), LocalDateTime.parse("2026-11-20T00:00:00")
        )
        val hourly = reader.summarize(AccountingMovementFilter(), SummaryBucket(SummaryInterval.HOUR, ZoneId.of("UTC")))
        assertThat(hourly.map { it.period }.distinct()).containsExactly(
            LocalDateTime.parse("2026-11-19T10:00:00"), LocalDateTime.parse("2026-11-20T10:00:00")
        )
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

    private fun movement(
        txId: String,
        at: LocalDateTime,
        type: AccountingTransactionType,
        sender: String,
        receiver: String,
        amount: String
    ) = AccountingTransactionEvent(
        txId = txId, eventId = "wallet-transfer:$txId", userId = sender, type = type, symbol = "USDT",
        asset = "USDT", amount = BigDecimal(amount), fee = null, source = "CORE_WALLET", referenceId = txId,
        side = null, price = null, quantity = null, occurredAt = at, transferCategory = type.name,
        senderPartyId = sender, receiverPartyId = receiver, senderWalletType = "MAIN", receiverWalletType = "MAIN",
        senderOwnerLevel = levelOf(sender), receiverOwnerLevel = levelOf(receiver),
        destinationAsset = "USDT", destinationAmount = BigDecimal(amount)
    )

    private fun levelOf(party: String) = when (party) {
        "system" -> "system"
        "u3" -> "LEGAL"
        else -> "NATURAL"
    }

    companion object {
        @Container
        @JvmField
        val postgres = PostgreSQLContainer<Nothing>("postgres:15-alpine").apply {
            withDatabaseName("eventlog_movement_test")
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
