package co.nilin.opex.wallet.app.service

import co.nilin.opex.common.OpexError
import co.nilin.opex.utility.error.data.OpexException
import co.nilin.opex.wallet.app.service.otc.GraphService
import co.nilin.opex.wallet.core.model.TransferCategory
import co.nilin.opex.wallet.core.model.WalletType
import co.nilin.opex.wallet.core.model.otc.ReservedStatus
import co.nilin.opex.wallet.core.model.otc.ReservedTransfer
import co.nilin.opex.wallet.core.model.otc.ReservedTransferType
import co.nilin.opex.wallet.core.service.PrecisionService
import co.nilin.opex.wallet.core.service.otc.RateService
import co.nilin.opex.wallet.core.spi.*
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.verifyNoInteractions
import org.mockito.Mockito.`when`
import java.math.BigDecimal

class TransferServiceTest {

    private val user = "user-uuid"
    private val reserveNumber = "reserve-number"
    private val walletOwnerManager = mock(WalletOwnerManager::class.java)
    private val reservedTransferManager = mock(ReservedTransferManager::class.java)
    private val transferManager = mock(TransferManager::class.java)
    private val transferService = TransferService(
        transferManager,
        mock(CurrencyServiceManager::class.java),
        mock(WalletManager::class.java),
        walletOwnerManager,
        GraphService(mock(RateService::class.java), mock(CurrencyServiceManager::class.java)),
        reservedTransferManager,
        mock(PrecisionService::class.java)
    )

    private fun givenReserve(
        type: ReservedTransferType,
        status: ReservedStatus = ReservedStatus.Created,
        reversalOf: String? = null
    ): Unit = runBlocking {
        `when`(walletOwnerManager.systemUuid).thenReturn("system")
        val reserve = ReservedTransfer(
            reserveNumber = reserveNumber,
            sourceSymbol = "BTC",
            destSymbol = "USDT",
            senderWalletType = WalletType.MAIN,
            senderUuid = user,
            receiverWalletType = WalletType.MAIN,
            receiverUuid = user,
            sourceAmount = BigDecimal.ONE,
            reservedDestAmount = BigDecimal.TEN,
            type = type,
            status = status,
            reversalOf = reversalOf
        )
        `when`(reservedTransferManager.fetchValidReserve(reserveNumber)).thenReturn(reserve)
        `when`(reservedTransferManager.findByReserveNumber(reserveNumber)).thenReturn(reserve)
    }

    private fun assertFails(error: OpexError, action: suspend () -> Unit) {
        val ex = assertThrows(OpexException::class.java) { runBlocking { action() } }
        assertEquals(error, ex.error)
    }

    @Test
    fun reverseRejectsMissingAndUncommittedSwaps() {
        fun assertInvalid() = assertFails(OpexError.InvalidReserveNumber) {
            transferService.reverseSwapByAdmin(reserveNumber, "admin")
        }
        assertInvalid()
        givenReserve(ReservedTransferType.INDIVIDUAL)
        assertInvalid()
        givenReserve(ReservedTransferType.IMPERSONATED, ReservedStatus.Expired)
        assertInvalid()
        verifyNoInteractions(transferManager)
    }

    @Test
    fun reverseRejectsReversalsByTypeOrOriginalReference() {
        fun assertRejected() = assertFails(OpexError.CannotReverseReversal) {
            transferService.reverseSwapByAdmin(reserveNumber, "admin")
        }
        givenReserve(ReservedTransferType.REVERSAL, ReservedStatus.Committed, "original")
        assertRejected()
        givenReserve(ReservedTransferType.REVERSAL, ReservedStatus.Committed)
        assertRejected()
        givenReserve(ReservedTransferType.INDIVIDUAL, ReservedStatus.Committed, "original")
        assertRejected()
        verifyNoInteractions(transferManager)
    }

    @Test
    fun reverseRejectsAlreadyReversedSwapBeforeSettlement() {
        givenReserve(ReservedTransferType.INDIVIDUAL, ReservedStatus.Committed)
        runBlocking { `when`(reservedTransferManager.hasReversal(reserveNumber)).thenReturn(true) }
        assertFails(OpexError.SwapAlreadyReversed) {
            transferService.reverseSwapByAdmin(reserveNumber, "admin")
        }
        verifyNoInteractions(transferManager)
    }

    @Test
    fun givenImpersonatedReserve_whenUserFinalizes_thenForbidden() {
        givenReserve(ReservedTransferType.IMPERSONATED)
        assertFails(OpexError.Forbidden) { transferService.advanceTransfer(reserveNumber, null, null, user) }
        assertFails(OpexError.Forbidden) { transferService.advanceTransfer(reserveNumber, null, null, null) }
    }

    // no currency is stubbed, so CurrencyNotFound means the access check passed and the transfer began

    @Test
    fun givenImpersonatedReserve_whenAdminFinalizes_thenTransferBegins() {
        givenReserve(ReservedTransferType.IMPERSONATED)
        assertFails(OpexError.CurrencyNotFound) {
            transferService.advanceTransferByAdmin(reserveNumber, null, null, applicator = "admin")
        }
    }

    @Test
    fun givenUnlimitedCategory_whenGenericTransfer_thenBadRequest() {
        listOf(
            TransferCategory.IMPERSONATED_WITHDRAW,
            TransferCategory.IMPERSONATED_PURCHASE_FINALIZED,
            TransferCategory.PURCHASE_FINALIZED_REVERSAL
        ).forEach {
            assertFails(OpexError.BadRequest) {
                transferService.transfer("BTC", WalletType.MAIN, user, WalletType.MAIN, "other", BigDecimal.ONE, null, null, it)
            }
        }
        assertFails(OpexError.CurrencyNotFound) {
            transferService.transfer(
                "BTC", WalletType.MAIN, user, WalletType.MAIN, "other", BigDecimal.ONE, null, null, TransferCategory.TRADE
            )
        }
    }

    @Test
    fun givenIndividualReserve_whenUserFinalizes_thenTransferBegins() {
        givenReserve(ReservedTransferType.INDIVIDUAL)
        assertFails(OpexError.CurrencyNotFound) { transferService.advanceTransfer(reserveNumber, null, null, user) }
    }
}
