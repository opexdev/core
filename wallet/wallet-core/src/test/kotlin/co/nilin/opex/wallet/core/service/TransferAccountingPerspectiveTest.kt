package co.nilin.opex.wallet.core.service

import co.nilin.opex.wallet.core.model.*
import java.math.BigDecimal
import co.nilin.opex.wallet.core.service.sample.VALID
import co.nilin.opex.wallet.core.spi.*
import io.mockk.*
import kotlinx.coroutines.runBlocking
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

class TransferAccountingPerspectiveTest {
    @Test
    fun `classifies commissions and rewards separately and emits withdrawals only for completion transfers`() = runBlocking<Unit> {
        val wallets = mockk<WalletManager>(relaxed = true)
        val owners = mockk<WalletOwnerManager>(relaxed = true)
        val transactions = mockk<TransactionManager>(relaxed = true)
        val submitter = mockk<AccountingTransactionEventSubmitter>(relaxed = true)
        val events = mutableListOf<AccountingTransactionEvent>()
        coEvery { owners.isWithdrawAllowed(any(), any()) } returns true
        coEvery { owners.isDepositAllowed(any(), any()) } returns true
        coEvery { wallets.isWithdrawAllowed(any(), any()) } returns true
        coEvery { wallets.isDepositAllowed(any(), any()) } returns true
        coEvery { wallets.findWalletById(any()) } returns VALID.SOURCE_WALLET
        coEvery { wallets.findWallet(any(), any(), any()) } returns BriefWallet(1, 1, BigDecimal.TEN, "BTC", WalletType.MAIN)
        coEvery { transactions.findTransactionByTransferRef(any()) } returns null
        coEvery { transactions.save(any()) } returns 42L
        coEvery { submitter.send(capture(events)) } returns Unit
        val history = mockk<UserTransactionManager>(relaxed = true)
        val manager = TransferManagerImpl(wallets, mockk(relaxed = true), owners, transactions, history, submitter)
        val scenarios = listOf(
            TransferCategory.TRADE to "TRADE",
            TransferCategory.FEE to "FEE",
            TransferCategory.PURCHASE_FINALIZED to "SWAP",
            TransferCategory.IMPERSONATED_PURCHASE_FINALIZED to "SWAP",
            TransferCategory.REFERRAL_COMMISSION to "REFERRAL",
            TransferCategory.REFERENT_COMMISSION to "REFERRAL",
            TransferCategory.REFERRAL_KYC_REWARD to "REWARD",
            TransferCategory.KYC_ACCEPTED_REWARD to "REWARD",
            TransferCategory.DEPOSIT to "DEPOSIT",
            TransferCategory.DEPOSIT_MANUALLY to "DEPOSIT",
            TransferCategory.WITHDRAW_ACCEPT to "WITHDRAW",
            TransferCategory.WITHDRAW_MANUALLY to "WITHDRAW",
            TransferCategory.IMPERSONATED_WITHDRAW to "WITHDRAW",
            TransferCategory.INTERNAL_TRANSFER to "WITHDRAW",
            TransferCategory.WITHDRAW_REQUEST to "WITHDRAW_HOLD",
            TransferCategory.WITHDRAW_CANCEL to "WITHDRAW_HOLD",
            TransferCategory.WITHDRAW_REJECT to "WITHDRAW_HOLD",
            TransferCategory.ORDER_CREATE to "ORDER_LOCK",
            TransferCategory.ORDER_CANCEL to "ORDER_LOCK",
            TransferCategory.ORDER_FINALIZED to "ORDER_LOCK",
            TransferCategory.NO_CATEGORY to "NO_CATEGORY",
            TransferCategory.NORMAL to "NO_CATEGORY"
        )
        // Every category must produce exactly one accounting event.
        assertThat(scenarios.map { it.first }.toSet()).isEqualTo(TransferCategory.values().toSet())
        scenarios.forEach { (category, expected) ->
            events.clear()
            manager.transfer(VALID.TRANSFER_COMMAND.copy(transferCategory = category,
                transferRef = "accountant:fiActions:${category.name}-action",
                operationId = "accountant-trade:execution-1"))
            if (expected == null) {
                assertThat(events).describedAs(category.name).isEmpty()
            } else {
                assertThat(events).describedAs(category.name).hasSize(1)
                assertThat(events.single().operationId).isEqualTo("accountant-trade:execution-1")
                assertThat(events.single().type).isEqualTo(expected)
                assertThat(events.single().transferCategory).isEqualTo(category.name)
                assertThat(events.single().financialActionId).isEqualTo("${category.name}-action")
                assertThat(events.single().walletTransactionRef).isEqualTo("42")
                if (category == TransferCategory.INTERNAL_TRANSFER) {
                    val amount = VALID.TRANSFER_COMMAND.amount.amount
                    coVerify {
                        history.save(match {
                            it.ownerId == VALID.SOURCE_WALLET_OWNER.id && it.balanceChange == -amount &&
                                it.category == UserTransactionCategory.WITHDRAW && it.txId == 42L
                        })
                        history.save(match {
                            it.ownerId == VALID.DEST_WALLET_OWNER.id && it.balanceChange == amount &&
                                it.category == UserTransactionCategory.DEPOSIT && it.txId == 42L
                        })
                    }
                }
                if (category == TransferCategory.IMPERSONATED_WITHDRAW) {
                    assertThat(events.single().withdrawStatus).isEqualTo("DONE")
                    assertThat(events.single().recordRole).isEqualTo("INTERNAL_MOVEMENT")
                }
                if (expected == "FEE") assertThat(events.single().recordRole).isEqualTo("FEE_SETTLEMENT")
                if (expected == "TRADE") assertThat(events.single().recordRole).isEqualTo("TRADE_SETTLEMENT")
                if (expected == "REFERRAL" || expected == "REWARD") {
                    assertThat(events.single().userId).isEqualTo(VALID.DEST_WALLET_OWNER.uuid)
                    assertThat(events.single().side).isEqualTo("IN")
                }
            }
        }
    }

    @Test
    fun `an impersonated withdrawal is only a hold while it stays between the user's own wallets`() = runBlocking<Unit> {
        val wallets = mockk<WalletManager>(relaxed = true)
        val transactions = mockk<TransactionManager>(relaxed = true)
        val submitter = mockk<AccountingTransactionEventSubmitter>(relaxed = true)
        val emitted = slot<AccountingTransactionEvent>()
        coEvery { wallets.findWalletById(any()) } returns VALID.SOURCE_WALLET
        coEvery { transactions.findTransactionByTransferRef(any()) } returns null
        coEvery { transactions.save(any()) } returns 42L
        coEvery { submitter.send(capture(emitted)) } returns Unit
        val manager = TransferManagerImpl(wallets, mockk(relaxed = true), mockk(relaxed = true), transactions,
            mockk(relaxed = true), submitter)

        manager.transfer(VALID.TRANSFER_COMMAND.copy(
            destWallet = VALID.DEST_WALLET.copy(owner = VALID.SOURCE_WALLET.owner, type = WalletType.CASHOUT),
            transferCategory = TransferCategory.IMPERSONATED_WITHDRAW,
            transferRef = "wallet:withdraw:w-1:CREATED"
        ))

        assertThat(emitted.captured.type).isEqualTo("WITHDRAW_HOLD")
        assertThat(emitted.captured.recordRole).isEqualTo("WITHDRAW_HOLD")
        assertThat(emitted.captured.withdrawStatus).isNull()
        assertThat(emitted.captured.side).isEqualTo("INTERNAL")
        assertThat(emitted.captured.operationId).isEqualTo("w-1")
    }

    @Test
    fun `incoming swap settlement belongs to recipient and preserves sender and receiver`() = runBlocking<Unit> {
        val wallets = mockk<WalletManager>(relaxed = true)
        val owners = mockk<WalletOwnerManager>(relaxed = true)
        val transactions = mockk<TransactionManager>(relaxed = true)
        val submitter = mockk<AccountingTransactionEventSubmitter>(relaxed = true)
        val emitted = slot<AccountingTransactionEvent>()
        coEvery { owners.isWithdrawAllowed(any(), any()) } returns true
        coEvery { owners.isDepositAllowed(any(), any()) } returns true
        coEvery { wallets.isWithdrawAllowed(any(), any()) } returns true
        coEvery { wallets.isDepositAllowed(any(), any()) } returns true
        coEvery { wallets.findWalletById(any()) } returns VALID.SOURCE_WALLET
        coEvery { transactions.findTransactionByTransferRef(any()) } returns null
        coEvery { transactions.save(any()) } returns 42L
        coEvery { submitter.send(capture(emitted)) } returns Unit
        val history = mockk<UserTransactionManager>(relaxed = true)
        val manager = TransferManagerImpl(wallets, mockk(relaxed = true), owners, transactions, history, submitter)
        val command = VALID.TRANSFER_COMMAND.copy(
            transferCategory = TransferCategory.PURCHASE_FINALIZED,
            transferRef = "reservation-1-deposit", operationId = "swap:reservation-1",
            perspectivePartyId = VALID.DEST_WALLET_OWNER.uuid
        )
        manager.transfer(command)
        val event = emitted.captured
        assertThat(event.side).isEqualTo("IN")
        assertThat(event.userId).isEqualTo(VALID.DEST_WALLET_OWNER.uuid)
        assertThat(event.senderPartyId).isEqualTo(VALID.SOURCE_WALLET_OWNER.uuid)
        assertThat(event.receiverPartyId).isEqualTo(VALID.DEST_WALLET_OWNER.uuid)
        assertThat(event.senderWalletId).isEqualTo("1")
        assertThat(event.receiverWalletId).isEqualTo("2")
        assertThat(event.operationId).isEqualTo("swap:reservation-1")
        assertThat(event.walletTransactionRef).isEqualTo("42")
        assertThat(event.businessReference).isEqualTo("reservation-1-deposit")
        assertThat(event.recordRole).isEqualTo("SWAP_SETTLEMENT")
        assertThat(event.fee).isNull()
    }
}
