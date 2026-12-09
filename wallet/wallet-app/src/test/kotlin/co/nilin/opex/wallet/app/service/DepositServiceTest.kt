package co.nilin.opex.wallet.app.service

import co.nilin.opex.common.security.Permissions
import co.nilin.opex.wallet.core.inout.Deposit
import co.nilin.opex.wallet.core.inout.TransferMethod
import co.nilin.opex.wallet.core.model.DepositStatus
import co.nilin.opex.wallet.core.model.DepositType
import co.nilin.opex.wallet.core.model.WalletType
import co.nilin.opex.wallet.core.spi.*
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.mockito.ArgumentCaptor
import org.mockito.Mockito.*
import java.math.BigDecimal

class DepositServiceTest {

    private val user = "user-uuid"
    private val userAccessProxy = mock(UserAccessProxy::class.java)
    private val traceDepositService = mock(TraceDepositService::class.java)
    private val transferService = mock(TransferService::class.java)
    private val depositPersister = mock(DepositPersister::class.java)

    private fun service() = DepositService(
        mock(WalletOwnerManager::class.java),
        mock(WalletManager::class.java),
        depositPersister,
        transferService,
        traceDepositService,
        mock(CurrencyServiceV2::class.java),
        mock(DepositEventSubmitter::class.java),
        mock(TransferManager::class.java),
        mock(CurrencyServiceManager::class.java),
        mock(ProfileProxy::class.java),
        userAccessProxy,
        depositSnapshotEnabled = false
    )

    private fun deposit(type: DepositType, method: TransferMethod? = null) = Deposit(
        ownerUuid = user,
        depositUuid = "deposit-uuid",
        currency = "USDT",
        amount = BigDecimal.TEN,
        note = null,
        transactionRef = "ref",
        status = DepositStatus.DONE,
        depositType = type,
        network = null,
        attachment = null,
        transferMethod = method
    )

    private fun givenPermissions(vararg permissions: String): Unit = runBlocking {
        `when`(userAccessProxy.getPermissions(user)).thenReturn(permissions.toSet())
    }

    @Test
    fun `chain deposit needs crypto deposit permission`(): Unit = runBlocking {
        givenPermissions(Permissions.User.DEPOSIT_FIAT)
        assertFalse(service().hasDepositPermission(deposit(DepositType.ON_CHAIN)))

        givenPermissions(Permissions.User.DEPOSIT_CRYPTO)
        assertTrue(service().hasDepositPermission(deposit(DepositType.ON_CHAIN)))
    }

    @Test
    fun `bank deposit needs fiat deposit permission`(): Unit = runBlocking {
        givenPermissions(Permissions.User.DEPOSIT_CRYPTO)
        assertFalse(service().hasDepositPermission(deposit(DepositType.OFF_CHAIN, TransferMethod.BANK_DEPOSIT)))

        givenPermissions(Permissions.User.DEPOSIT_FIAT)
        assertTrue(service().hasDepositPermission(deposit(DepositType.OFF_CHAIN, TransferMethod.BANK_DEPOSIT)))
    }

    @Test
    fun `manual and voucher deposits are not checked`(): Unit = runBlocking {
        assertTrue(service().hasDepositPermission(deposit(DepositType.OFF_CHAIN, TransferMethod.MANUALLY)))
        assertTrue(service().hasDepositPermission(deposit(DepositType.OFF_CHAIN, TransferMethod.VOUCHER)))
        verifyNoInteractions(userAccessProxy)
    }

    @Test
    fun `chain deposit without permission is saved invalid and not credited`(): Unit = runBlocking {
        givenPermissions()

        val result = service().deposit(
            symbol = "USDT",
            receiverUuid = user,
            receiverWalletType = WalletType.MAIN,
            senderUuid = null,
            amount = BigDecimal.TEN,
            description = null,
            transferRef = "tx-hash",
            chain = "TRX",
            attachment = null,
            depositType = DepositType.ON_CHAIN,
            gatewayUuid = null,
            transferMethod = null,
            applicator = null
        )

        assertNull(result)
        val saved = ArgumentCaptor.forClass(Deposit::class.java)
        verify(traceDepositService).saveDepositInNewTransaction(saved.capture() ?: deposit(DepositType.ON_CHAIN))
        assertEquals(DepositStatus.INVALID, saved.value.status)
        verifyNoInteractions(transferService, depositPersister)
    }
}
