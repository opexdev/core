package co.nilin.opex.eventlog.ports.postgres.impl

import co.nilin.opex.eventlog.core.funding.FundingRecord
import co.nilin.opex.eventlog.core.swap.SwapRecord
import co.nilin.opex.eventlog.core.trade.RichTradeRecord
import co.nilin.opex.eventlog.ports.postgres.config.PostgresConfig
import kotlinx.coroutines.delay
import kotlinx.coroutines.reactive.awaitFirst
import kotlinx.coroutines.runBlocking
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.autoconfigure.ImportAutoConfiguration
import org.springframework.boot.autoconfigure.data.r2dbc.R2dbcDataAutoConfiguration
import org.springframework.boot.autoconfigure.data.r2dbc.R2dbcRepositoriesAutoConfiguration
import org.springframework.boot.autoconfigure.r2dbc.R2dbcAutoConfiguration
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.r2dbc.core.DatabaseClient
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.testcontainers.containers.PostgreSQLContainer
import org.testcontainers.junit.jupiter.Container
import org.testcontainers.junit.jupiter.Testcontainers
import java.math.BigDecimal
import java.time.LocalDateTime

/** Kafka may deliver an event again. A real database is needed here: mocks cannot show which exception a repeat raises. */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(
    classes = [PostgresConfig::class, SwapLogPersister::class, FundingLogPersister::class, RichTradeLogPersister::class,
        PublishedEventPersisterImpl::class]
)
@ImportAutoConfiguration(
    R2dbcAutoConfiguration::class, R2dbcDataAutoConfiguration::class, R2dbcRepositoriesAutoConfiguration::class
)
class ReplayedEventIT {

    @Autowired
    private lateinit var swaps: SwapLogPersister

    @Autowired
    private lateinit var funding: FundingLogPersister

    @Autowired
    private lateinit var trades: RichTradeLogPersister

    @Autowired
    private lateinit var published: PublishedEventPersisterImpl

    @Autowired
    private lateinit var db: DatabaseClient

    private val time = LocalDateTime.parse("2026-11-18T10:00:00")

    @BeforeEach
    fun waitForSchema() = runBlocking<Unit> {
        repeat(50) {
            if (runCatching { TABLES.forEach { count(it) } }.isSuccess) return@runBlocking
            delay(200)
        }
    }

    @Test
    fun `a repeated swap is stored once and a different one with its id is refused`() = runBlocking<Unit> {
        val swap = SwapRecord(
            uuid = "customer", txId = "swap-1", sourceAsset = "USDT", sourceAmount = BigDecimal("10"), destAsset = "IRT",
            destAmount = BigDecimal("2946310"), sourceTransactionId = "101",
            destinationTransactionId = "102", status = "COMPLETED", createDate = time
        )
        val first = swaps.save(swap, "swap", 0, 1)

        assertThat(swaps.save(swap, "swap", 0, 1).txId).isEqualTo(first.txId)
        assertThat(swaps.save(swap, "swap", 0, 9).txId).isEqualTo(first.txId)
        assertThatThrownBy { runBlocking { swaps.save(swap.copy(sourceAmount = BigDecimal("11")), "swap", 0, 10) } }
            .hasMessageContaining("Conflicting swap")
        assertThat(count("opex_swaps")).isEqualTo(1)
    }

    @Test
    fun `a repeated funding event is stored once`() = runBlocking<Unit> {
        val event = FundingRecord(
            "withdraw-lifecycle:w:DONE", "w", "WITHDRAW", "customer", currency = "IRT", amount = BigDecimal("500000"),
            status = "DONE", occurredAt = time
        )
        val first = funding.save(event, "withdraw_request", 0, 1)

        assertThat(funding.save(event, "withdraw_request", 0, 1).eventId).isEqualTo(first.eventId)
        assertThat(count("opex_funding_operations")).isEqualTo(1)
    }

    @Test
    fun `a repeated trade is stored once`() = runBlocking<Unit> {
        val trade = RichTradeRecord(
            executionReference = "execution-1", originalTradeId = 1, pair = "BTC_USDT",
            takerOuid = "taker-order", takerUuid = "taker", takerOrderId = 11, takerDirection = "BID",
            takerPrice = BigDecimal("20000"), takerQuantity = BigDecimal("5"),
            takerQuoteQuantity = BigDecimal("100000"), takerRemainedQuantity = BigDecimal("4"),
            takerCommision = BigDecimal("0.1"), takerCommisionAsset = "BTC",
            makerOuid = "maker-order", makerUuid = "maker", makerOrderId = 12, makerDirection = "ASK",
            makerPrice = BigDecimal("19000"), makerQuantity = BigDecimal("2"),
            makerQuoteQuantity = BigDecimal("38000"), makerRemainedQuantity = BigDecimal("1"),
            makerCommision = BigDecimal("2"), makerCommisionAsset = "USDT",
            matchedPrice = BigDecimal("19000"), matchedQuantity = BigDecimal("1"),
            tradeDateTime = time, baseAsset = "BTC", quoteAsset = "USDT"
        )
        val first = trades.save(trade, "richTrade", 0, 1)

        assertThat(trades.save(trade, "richTrade", 0, 1).executionReference).isEqualTo(first.executionReference)
        assertThat(count("opex_rich_trades")).isEqualTo(1)
    }

    @Test
    fun `a repeated published event is stored once`() = runBlocking<Unit> {
        repeat(2) { published.save("topic", 0, 1, "key", "{}", time) }

        assertThat(count("opex_published_events")).isEqualTo(1)
    }

    private suspend fun count(table: String): Long =
        db.sql("select count(*) as n from $table").map { row -> row.get("n") as Long }.one().awaitFirst()

    companion object {
        private val TABLES = listOf("opex_swaps", "opex_funding_operations", "opex_rich_trades", "opex_published_events")

        @Container
        @JvmField
        val postgres = PostgreSQLContainer<Nothing>("postgres:15-alpine").apply {
            withDatabaseName("eventlog_replay_test")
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
