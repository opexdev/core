package co.nilin.opex.price.ports.postgres.dao

import co.nilin.opex.price.ports.postgres.model.RateHistoryModel
import co.nilin.opex.price.ports.postgres.support.PostgresTestApp
import kotlinx.coroutines.reactive.awaitFirstOrNull
import kotlinx.coroutines.reactive.awaitSingle
import kotlinx.coroutines.runBlocking
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.testcontainers.containers.PostgreSQLContainer
import org.testcontainers.junit.jupiter.Container
import org.testcontainers.junit.jupiter.Testcontainers
import org.testcontainers.utility.DockerImageName
import java.math.BigDecimal
import java.time.LocalDateTime

@Testcontainers
@SpringBootTest(classes = [PostgresTestApp::class], webEnvironment = SpringBootTest.WebEnvironment.NONE)
class PriceAtQueryTest {

    @Autowired
    private lateinit var rateHistoryRepository: RateHistoryRepository

    private val base = LocalDateTime.parse("2026-11-20T10:00:00")

    @BeforeEach
    fun cleanRateHistory(): Unit = runBlocking {
        rateHistoryRepository.deleteAll().awaitFirstOrNull()
    }

    private suspend fun seed(symbol: String, price: String, at: LocalDateTime, source: String = "AUTO") {
        rateHistoryRepository.save(
            RateHistoryModel(symbol = symbol, price = BigDecimal(price), createdDate = at, source = source)
        ).awaitSingle()
    }

    @Test
    fun `returns the last price at or before each moment, in request order`(): Unit = runBlocking {
        seed("USDT-IRT", "280000", base)
        seed("USDT-IRT", "289000", base.plusMinutes(10), source = "MANUAL")
        seed("BTC-USDT", "90000", base.plusMinutes(5))

        val rows = rateHistoryRepository.findPricesAt(
            arrayOf("USDT-IRT", "USDT-IRT", "USDT-IRT", "BTC-USDT", "ETH-USDT"),
            arrayOf(
                base.plusMinutes(9).toString(),   // between ticks -> earlier price
                base.plusMinutes(10).toString(),  // exactly on a tick -> that tick
                base.minusMinutes(1).toString(),  // before any price -> none
                base.plusDays(1).toString(),
                base.toString()                   // unknown symbol -> none
            )
        ).collectList().awaitSingle()

        assertThat(rows.map { it.idx }).containsExactly(1L, 2L, 3L, 4L, 5L)
        assertThat(rows[0].price).isEqualByComparingTo("280000")
        assertThat(rows[0].createdDate).isEqualTo(base)
        assertThat(rows[1].price).isEqualByComparingTo("289000")
        assertThat(rows[1].source).isEqualTo("MANUAL")
        assertThat(rows[2].price).isNull()
        assertThat(rows[3].price).isEqualByComparingTo("90000")
        assertThat(rows[4].price).isNull()
    }

    companion object {
        @Container
        @JvmStatic
        val postgres = PostgreSQLContainer(DockerImageName.parse("postgres:14.9"))
            .withDatabaseName("opex_test")
            .withUsername("opex")
            .withPassword("hiopex")

        @DynamicPropertySource
        @JvmStatic
        fun registerDynamicProperties(registry: DynamicPropertyRegistry) {
            registry.add("spring.r2dbc.url") {
                "r2dbc:postgresql://${postgres.host}:${postgres.getMappedPort(PostgreSQLContainer.POSTGRESQL_PORT)}/${postgres.databaseName}"
            }
            registry.add("spring.r2dbc.username", postgres::getUsername)
            registry.add("spring.r2dbc.password", postgres::getPassword)
            registry.add("spring.datasource.url", postgres::getJdbcUrl)
            registry.add("spring.datasource.username", postgres::getUsername)
            registry.add("spring.datasource.password", postgres::getPassword)
        }
    }
}
