package co.nilin.opex.wallet.app.service

import co.nilin.opex.wallet.app.KafkaEnabledTest
import co.nilin.opex.wallet.core.inout.CurrencyCommand
import co.nilin.opex.wallet.core.model.*
import co.nilin.opex.wallet.core.spi.*
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import java.math.BigDecimal
import java.time.LocalDateTime
import java.util.*

class UserTransactionManagerImplIT : KafkaEnabledTest() {
    @Autowired
    lateinit var userTransactionManager: UserTransactionManager

    @Autowired
    lateinit var transactionManager: TransactionManager

    @Autowired
    lateinit var currencyService: CurrencyServiceManager

    @Autowired
    lateinit var walletManager: WalletManager

    @Autowired
    lateinit var walletOwnerManager: WalletOwnerManager

    val eth = "UT_ETH"
    val usdt = "UT_USDT"
    val noon: LocalDateTime = LocalDateTime.parse("2026-11-18T12:00:00")
    var userUuid: String? = null
    var owner: WalletOwner? = null
    var wallet: Wallet? = null

    /** Two trades whose fees were saved interleaved, then two old rows without an operation id, all close in time. */
    @BeforeEach
    fun setup() {
        userUuid = UUID.randomUUID().toString()
        setupWallet(userUuid!!)
        runBlocking {
            saveUserTransaction("a-trade", UserTransactionCategory.TRADE, eth, noon, "a")
            saveUserTransaction("b-trade", UserTransactionCategory.TRADE, eth, noon.plusSeconds(1), "b")
            saveUserTransaction("a-fee", UserTransactionCategory.FEE, eth, noon.plusSeconds(2), "a")
            saveUserTransaction("b-fee", UserTransactionCategory.FEE, usdt, noon.plusSeconds(1), "b")
            saveUserTransaction("legacy-1", UserTransactionCategory.TRADE, eth, noon.plusSeconds(3), null)
            saveUserTransaction("legacy-2", UserTransactionCategory.FEE, eth, noon.plusSeconds(3), null)
        }
    }

    @Test
    fun givenInterleavedOperations_whenGetHistory_thenGroupedByOperationWithTradeBeforeFee() {
        runBlocking {
            assertEquals(
                listOf("legacy-2", "legacy-1", "b-trade", "b-fee", "a-trade", "a-fee"),
                history().map { it.description }
            )
            assertEquals(
                listOf("a-trade", "a-fee", "b-trade", "b-fee", "legacy-1", "legacy-2"),
                history(asc = true).map { it.description }
            )
        }
    }

    @Test
    fun givenInterleavedOperations_whenGetHistoryByPage_thenPagesKeepTheOrder() {
        runBlocking {
            val pages = (0..2).flatMap { history(limit = 2, offset = it * 2) }

            assertEquals(history().map { it.id }, pages.map { it.id })
        }
    }

    @Test
    fun givenCurrency_whenGetHistory_thenOrderAndTransactionDataKept() {
        runBlocking {
            val rows = history(currency = eth)

            assertEquals(listOf("legacy-2", "legacy-1", "b-trade", "a-trade", "a-fee"), rows.map { it.description })
            val fee = rows.last()
            assertEquals(userUuid, fee.userId)
            assertEquals("a", fee.operationId)
            assertEquals("a-fee-action", fee.financialActionId)
            assertEquals(transactionId("a-fee"), fee.walletTransactionId)
            assertEquals(noon.plusSeconds(2), fee.date)
        }
    }

    @Test
    fun givenCategoryAndTimeRange_whenGetHistory_thenStartExcludedAndEndIncluded() {
        runBlocking {
            assertEquals(
                listOf("b-trade", "b-fee", "a-fee"),
                history(startTime = noon, endTime = noon.plusSeconds(2)).map { it.description }
            )
            assertEquals(
                listOf("legacy-1", "b-trade", "a-trade"),
                history(category = UserTransactionCategory.TRADE).map { it.description }
            )
        }
    }

    @Test
    fun givenFilters_whenCountHistory_thenSameAsHistorySize() {
        runBlocking {
            assertEquals(6, userTransactionManager.getTransactionHistoryCount(userUuid, null, null, null, null))
            assertEquals(5, userTransactionManager.getTransactionHistoryCount(userUuid, eth, null, null, null))
            assertEquals(
                3, userTransactionManager.getTransactionHistoryCount(userUuid, null, null, noon, noon.plusSeconds(2))
            )
        }
    }

    private suspend fun history(
        currency: String? = null,
        category: UserTransactionCategory? = null,
        startTime: LocalDateTime? = null,
        endTime: LocalDateTime? = null,
        asc: Boolean = false,
        limit: Int = 100,
        offset: Int = 0
    ) = userTransactionManager.getTransactionHistory(
        userUuid, currency, category, startTime, endTime, asc, limit, offset
    )

    private suspend fun transactionId(name: String) =
        transactionManager.findTransactionByTransferRef("$name-$userUuid")!!.id

    private suspend fun saveUserTransaction(
        name: String,
        category: UserTransactionCategory,
        currency: String,
        date: LocalDateTime,
        operationId: String?
    ) {
        val txId = transactionManager.save(
            Transaction(
                wallet!!, wallet!!, BigDecimal.ONE, BigDecimal.ONE, name, "$name-$userUuid", TransferCategory.NORMAL, date
            )
        )
        userTransactionManager.save(
            UserTransaction(
                owner!!.id!!, txId, currency, BigDecimal.valueOf(100), BigDecimal.ONE, category, name,
                date = date, operationId = operationId, financialActionId = "$name-action"
            )
        )
    }

    fun setupWallet(uuid: String) {
        runBlocking {
            listOf(eth, usdt).forEach {
                currencyService.createNewCurrency(CurrencyCommand(name = it, symbol = it, precision = BigDecimal.ONE), true)
            }
            val currency = currencyService.fetchCurrency(FetchCurrency(symbol = eth))!!
            owner = walletOwnerManager.createWalletOwner(uuid, "not set", "")
            wallet = walletManager.createWallet(owner!!, Amount(currency, BigDecimal.TEN), currency, WalletType.MAIN)
        }
    }
}
