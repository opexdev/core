package co.nilin.opex.eventlog.ports.postgres.impl

import co.nilin.opex.eventlog.core.swap.SwapRecord
import co.nilin.opex.eventlog.ports.postgres.config.PostgresConfig
import kotlinx.coroutines.reactive.awaitFirstOrNull
import kotlinx.coroutines.runBlocking
import org.assertj.core.api.Assertions.assertThat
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

@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(classes = [PostgresConfig::class, SwapLogPersister::class])
@ImportAutoConfiguration(
    R2dbcAutoConfiguration::class, R2dbcDataAutoConfiguration::class, R2dbcRepositoriesAutoConfiguration::class
)
class SwapMarketPriceIT {

    @Autowired
    private lateinit var swaps: SwapLogPersister

    @Autowired
    private lateinit var db: DatabaseClient

    private val base = LocalDateTime.parse("2026-11-20T10:00:00")

    @Test
    fun `the market price of a swap is the last trade before it, in either direction and without self-trades`() = runBlocking<Unit> {
        saveWithSchemaRetry(swap("early", 1, "IRT", "USDT", 0))
        swaps.save(swap("buy", 2, "IRT", "USDT", 10), "swap", 0, 2)
        swaps.save(swap("sell", 3, "USDT", "IRT", 20), "swap", 0, 3)
        swaps.save(swap("other-pair", 4, "BTC", "IRT", 20), "swap", 0, 4)
        trade(1, 5, "294000")
        trade(2, 9, "294806")
        trade(3, 10, "200000", taker = "u1", maker = "u1")
        trade(4, 15, "295100")
        trade(5, 25, "299000")

        val prices = swaps.marketPrices(listOf("early", "buy", "sell", "other-pair"))

        assertThat(prices.keys).containsExactlyInAnyOrder("buy", "sell")
        with(prices.getValue("buy")) {
            assertThat(price).isEqualByComparingTo("294806")
            assertThat(baseAsset to quoteAsset).isEqualTo("USDT" to "IRT")
            assertThat(tradeDate).isEqualTo(base.plusMinutes(9))
        }
        assertThat(prices.getValue("sell").price).isEqualByComparingTo("295100")
        assertThat(swaps.marketPrices(emptyList())).isEmpty()
    }

    private suspend fun saveWithSchemaRetry(swap: SwapRecord) {
        var lastError: Throwable? = null
        repeat(30) {
            try {
                swaps.save(swap, "swap", 0, 1); return
            } catch (ex: Throwable) {
                lastError = ex
                Thread.sleep(200)
            }
        }
        throw IllegalStateException("Failed to persist swap after retries", lastError)
    }

    private fun swap(id: String, tx: Int, from: String, to: String, minute: Long) = SwapRecord(
        uuid = "u1", txId = id, sourceAsset = from, sourceAmount = BigDecimal.TEN, destAsset = to,
        destAmount = BigDecimal.TEN, sourceTransactionId = "s$tx", destinationTransactionId = "d$tx",
        createDate = base.plusMinutes(minute)
    )

    private suspend fun trade(id: Long, minute: Long, price: String, taker: String = "u1", maker: String = "u2") {
        val at = base.plusMinutes(minute)
        db.sql(
            """
            insert into opex_rich_trades (execution_reference, original_trade_id, pair,
                taker_ouid, taker_uuid, taker_order_id, taker_direction, taker_price, taker_quantity, taker_quote_quantity,
                taker_remained_quantity, taker_commision, taker_commision_asset,
                maker_ouid, maker_uuid, maker_order_id, maker_direction, maker_price, maker_quantity, maker_quote_quantity,
                maker_remained_quantity, maker_commision, maker_commision_asset,
                matched_price, matched_quantity, trade_date_time, base_asset, quote_asset,
                source_topic, source_partition, source_offset, captured_at)
            values ('e$id', $id, 'USDT_IRT', 'to$id', '$taker', $id, 'BID', $price, 1, $price, 0, 0, 'USDT',
                'mo$id', '$maker', $id, 'ASK', $price, 1, $price, 0, 0, 'IRT',
                $price, 1, '$at', 'USDT', 'IRT', 'trade', 0, $id, '$at')
            """
        ).fetch().rowsUpdated().awaitFirstOrNull()
    }

    companion object {
        @Container
        @JvmField
        val postgres = PostgreSQLContainer<Nothing>("postgres:15-alpine").apply {
            withDatabaseName("eventlog_swap_price_test")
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
