package co.nilin.opex.eventlog.app.service

import co.nilin.opex.eventlog.core.accounting.AccountingTransactionEvent
import co.nilin.opex.eventlog.core.accounting.AccountingTransactionType
import co.nilin.opex.eventlog.core.accounting.resolveMovementDetail
import co.nilin.opex.eventlog.core.funding.FundingRecord
import co.nilin.opex.eventlog.core.swap.SwapRecord
import co.nilin.opex.eventlog.core.trade.RichTradeRecord
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.time.LocalDateTime

class MovementDetailTest {

    private val at = LocalDateTime.parse("2026-11-20T10:00:05")
    private val tradeTime = LocalDateTime.parse("2026-11-20T10:00:00")

    private fun tx(type: AccountingTransactionType, asset: String) = AccountingTransactionEvent(
        txId = "1", userId = "u1", type = type, symbol = asset, asset = asset, amount = BigDecimal.ONE, fee = null,
        source = "CORE_WALLET", referenceId = "1", side = null, price = null, quantity = null, occurredAt = at,
        operationId = "op-1", senderPartyId = "u1", receiverPartyId = "u2"
    )

    private val trade = RichTradeRecord(
        executionReference = "op-1", originalTradeId = 1, pair = "BTC_USDT",
        takerOuid = "o1", takerUuid = "u1", takerOrderId = 1, takerDirection = "ASK", takerPrice = BigDecimal.ONE,
        takerQuantity = BigDecimal.ONE, takerQuoteQuantity = BigDecimal.ONE, takerRemainedQuantity = BigDecimal.ZERO,
        takerCommision = BigDecimal.ZERO, takerCommisionAsset = "USDT",
        makerOuid = "o2", makerUuid = "u2", makerOrderId = 2, makerDirection = "BID", makerPrice = BigDecimal.ONE,
        makerQuantity = BigDecimal.ONE, makerQuoteQuantity = BigDecimal.ONE, makerRemainedQuantity = BigDecimal.ZERO,
        makerCommision = BigDecimal.ZERO, makerCommisionAsset = "BTC",
        matchedPrice = BigDecimal.ONE, matchedQuantity = BigDecimal.ONE, tradeDateTime = tradeTime,
        baseAsset = "BTC", quoteAsset = "USDT"
    )

    @Test
    fun `whoever receives the base currency buys, whoever sends it sells`() {
        val base = resolveMovementDetail(tx(AccountingTransactionType.TRADE, "BTC"), trade, null, null)
        assertThat(base.senderTradeSide).isEqualTo("SELL")
        assertThat(base.receiverTradeSide).isEqualTo("BUY")
        assertThat(base.parentDate).isEqualTo(tradeTime)
        assertThat(base.market).isEqualTo("BTC/USDT")
        assertThat(base.tradePrice).isEqualByComparingTo(BigDecimal.ONE)

        val quote = resolveMovementDetail(tx(AccountingTransactionType.TRADE, "USDT"), trade, null, null)
        assertThat(quote.senderTradeSide).isEqualTo("BUY")
        assertThat(quote.receiverTradeSide).isEqualTo("SELL")
    }

    @Test
    fun `fees have no side but keep the trade date`() {
        val fee = resolveMovementDetail(tx(AccountingTransactionType.FEE, "USDT"), trade, null, null)
        assertThat(fee.senderTradeSide).isNull()
        assertThat(fee.receiverTradeSide).isNull()
        assertThat(fee.parentDate).isEqualTo(tradeTime)
        assertThat(fee.market).isEqualTo("BTC/USDT")
        assertThat(fee.tradePrice).isNull()
    }

    @Test
    fun `swap rate is what the customer received per unit given`() {
        val swap = SwapRecord(
            uuid = "customer", txId = "op-1", sourceAsset = "BTC", sourceAmount = BigDecimal("0.002"),
            destAsset = "ETH", destAmount = BigDecimal("0.07142"), sourceTransactionId = "10",
            destinationTransactionId = "11", createDate = tradeTime
        )
        val detail = resolveMovementDetail(tx(AccountingTransactionType.SWAP, "BTC"), null, swap, null)
        assertThat(detail.swapRate).isEqualByComparingTo("35.71")
        assertThat(detail.swapCustomerUuid).isEqualTo("customer")
        assertThat(detail.market).isEqualTo("BTC/ETH")
        assertThat(detail.parentDate).isEqualTo(tradeTime)
    }

    @Test
    fun `withdrawals use their DONE time; movements without a parent use their own time`() {
        val doneAt = LocalDateTime.parse("2026-11-20T11:30:00")
        val done = FundingRecord(
            eventId = "e1", operationId = "op-1", type = "WITHDRAW", userId = "u1", currency = "IRT",
            amount = BigDecimal.TEN, status = "DONE", completedAt = doneAt, occurredAt = doneAt
        )
        assertThat(resolveMovementDetail(tx(AccountingTransactionType.WITHDRAW, "IRT"), null, null, done).parentDate)
            .isEqualTo(doneAt)
        assertThat(resolveMovementDetail(tx(AccountingTransactionType.REWARD, "USDT"), null, null, null).parentDate)
            .isEqualTo(at)
    }
}
