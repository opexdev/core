package co.nilin.opex.wallet.app.service

import co.nilin.opex.common.security.Permissions
import co.nilin.opex.wallet.app.dto.*
import co.nilin.opex.wallet.core.inout.*
import co.nilin.opex.wallet.core.inout.otp.OTPType
import co.nilin.opex.wallet.core.model.*
import co.nilin.opex.wallet.core.service.InternalTransferService
import co.nilin.opex.wallet.core.service.GatewayService
import co.nilin.opex.utility.error.data.OpexException
import org.junit.jupiter.api.assertThrows
import co.nilin.opex.wallet.core.model.WithdrawType
import co.nilin.opex.wallet.core.service.WithdrawService
import co.nilin.opex.wallet.core.spi.*
import co.nilin.opex.wallet.ports.kafka.listener.model.DepositEvent
import co.nilin.opex.wallet.ports.kafka.listener.model.WithdrawRequestEvent
import co.nilin.opex.wallet.ports.kafka.listener.submitter.DepositSubmitter
import co.nilin.opex.wallet.ports.kafka.listener.submitter.WithdrawRequestSubmitter
import io.mockk.*
import kotlinx.coroutines.runBlocking
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.kafka.core.KafkaTemplate
import org.springframework.kafka.support.SendResult
import org.springframework.util.concurrent.SettableListenableFuture
import java.math.BigDecimal
import java.time.LocalDateTime

class FundingPublicationTest {
    private class Fixture {
        val owners = mockk<WalletOwnerManager>()
        val wallets = mockk<WalletManager>()
        val currencies = mockk<CurrencyServiceManager>()
        val gateway = mockk<CurrencyServiceV2>()
        val gateways = mockk<GatewayService>()
        val addresses = mockk<AddressHolderProxy>()
        val users = mockk<UserAccessProxy>()
        val otp = mockk<OtpProxy>()
        val profile = mockk<ProfileProxy>()
        val codes = mockk<WithdrawOtpPersister>()
        val stored = mutableListOf<Withdraw>()
        val transfers = mockk<TransferManager>()
        val deposits = mockk<DepositPersister>()
        val withdrawals = mockk<WithdrawPersister>()
        val transactions = mockk<TransactionManager>()
        val eventOrder = mutableListOf<String>()
        val depositEvents = mutableListOf<DepositEvent>()
        val withdrawEvents = mutableListOf<WithdrawRequestEvent>()
        val commands = mutableListOf<TransferCommand>()
        val currency = CurrencyCommand("USDT", precision = BigDecimal("0.000001"))
        val customer = WalletOwner(1, "customer", "Customer", "registered", true, true, true)
        val system = customer.copy(id = 2, uuid = "system")
        val admin = customer.copy(id = 3, uuid = "admin")
        val depositKafka = mockk<KafkaTemplate<String, DepositEvent>>()
        val withdrawKafka = mockk<KafkaTemplate<String?, WithdrawRequestEvent>>()
        val transferService = TransferService(transfers, currencies, wallets, owners, mockk(), mockk(), mockk(), mockk())
        val withdrawService: WithdrawService
        val depositService: DepositService

        init {
            every { owners.systemUuid } returns "system"
            coEvery { owners.findWalletOwner(any()) } answers {
                when (firstArg<String>()) { "customer" -> customer; "admin" -> admin; else -> system }
            }
            coEvery { currencies.fetchCurrency(any()) } returns currency
            coEvery { wallets.findWalletByOwnerAndCurrencyAndType(any(), any(), any()) } answers {
                val owner = firstArg<WalletOwner>()
                Wallet(owner.id!! * 10, owner, Amount(currency, BigDecimal("10000")), currency, secondArg(), 0)
            }
            coEvery { wallets.findWalletById(any()) } returns Wallet(11, customer,
                Amount(currency, BigDecimal("10000")), currency, WalletType.CASHOUT, 0)
            coEvery { transfers.transfer(capture(commands)) } answers {
                val c = firstArg<TransferCommand>()
                TransferResultDetailed(TransferResult(1, c.sourceWallet.owner.uuid, c.sourceWallet.type,
                    c.sourceWallet.balance, c.sourceWallet.balance, c.amount, c.destWallet.owner.uuid,
                    c.destWallet.type, c.destAmount, c.sourceWallet.id, c.destWallet.id), "wallet-tx")
            }
            coEvery { deposits.persist(any()) } answers { firstArg<Deposit>().copy(id = 41) }
            coEvery { deposits.existsByTransactionRef(any()) } returns false
            coEvery { transactions.findTransactionByTransferRef(any()) } returns null
            coEvery { withdrawals.persist(any()) } answers { firstArg<Withdraw>().copy(withdrawId = 42) }
            every { depositKafka.send(any<String>(), any<String>(), capture(depositEvents)) } answers {
                eventOrder.add("deposit")
                SettableListenableFuture<SendResult<String, DepositEvent>>().apply { set(mockk()) }
            }
            every { withdrawKafka.send(any<String>(), any<String>(), capture(withdrawEvents)) } answers {
                eventOrder.add(thirdArg<WithdrawRequestEvent>().status.name)
                SettableListenableFuture<SendResult<String?, WithdrawRequestEvent>>().apply { set(mockk()) }
            }
            depositService = DepositService(owners, wallets, deposits, transferService, TraceDepositService(deposits),
                gateway, DepositSubmitter(depositKafka), transfers, currencies, mockk(),
                mockk { coEvery { getPermissions(any()) } returns Permissions.User.all }, true)
            val internalTransfers = InternalTransferService(
                owners, wallets, deposits, withdrawals, transfers, DepositSubmitter(depositKafka),
                WithdrawRequestSubmitter(withdrawKafka), true, users, addresses, "system", setOf("IRT")
            )
            withdrawService = WithdrawService(withdrawals, wallets, owners, currencies, transfers, mockk(relaxed = true),
                gateways, mockk(relaxed = true), mockk(), WithdrawRequestSubmitter(withdrawKafka), null, otp, profile, codes,
                mockk { coEvery { getAddressRegex(any()) } returns null }, "system", false, false,
                internalTransfers)
        }
    }

    private fun internalFixture() = Fixture().apply {
        coEvery { withdrawals.persist(any()) } answers {
            firstArg<Withdraw>().copy(withdrawId = 42).also { stored.add(it) }
        }
        coEvery { withdrawals.lockByWithdrawUuid(any()) } answers { stored.last().copy() }
        coEvery { withdrawals.findByWithdrawUuid(any()) } answers { stored.last().copy() }
        coEvery { profile.withdrawMethods("token") } returns setOf(OTPType.SMS, OTPType.TOTP)
        coEvery { codes.findByWithdrawUuid(any()) } answers {
            listOf(WithdrawOtp(firstArg(), "previous", OTPType.SMS))
        }
        coEvery { codes.save(any()) } returns Unit
        coEvery { otp.verifyTotp("customer", "123456") } returns true
        coEvery { users.getPermissions("receiver") } returns setOf(Permissions.User.DEPOSIT_CRYPTO)
        coEvery { owners.findWalletOwner("receiver") } returns customer.copy(id = 4, uuid = "receiver")
        coEvery { users.findRecipient("token", "01234515") } returns TransferRecipient("receiver", "A", "B")
        coEvery { gateways.fetchGateway("ofg", "USDT") } returns OffChainGatewayCommand(
            TransferMethod.INTERNAL, currencySymbol = "USDT", withdrawMax = BigDecimal.TEN, withdrawFee = BigDecimal.ONE
        )
        coEvery { gateways.fetchGateway("ong", "USDT") } returns OnChainGatewayCommand(
            implementationSymbol = "USDT", chain = "ETH", decimal = 6, currencySymbol = "USDT",
            withdrawMax = BigDecimal.TEN, withdrawFee = BigDecimal.ONE
        )
    }

    private fun request(gateway: String = "ofg", address: String = "01234515") =
        WithdrawCommand("customer", "USDT", BigDecimal.TEN, null, address, null, null, gateway, null, null)

    @Test
    fun `internal withdrawals settle the full amount once after the last OTP`() = runBlocking<Unit> {
        for ((gateway, address, recipient) in listOf(
            Triple("ofg", "01234515", "receiver"),
            Triple("ong", "assigned", "receiver"),
            Triple("ong", "reserved", "system")
        )) {
            val f = internalFixture()
            coEvery { f.addresses.findHolder("token", address, "ETH", null) } returns
                InternalAddress(true, recipient.takeUnless { it == "system" })
            val permissions = setOf(Permissions.User.WITHDRAW_CRYPTO)
            val pending = f.withdrawService.requestWithdraw(request(gateway, address), "token", permissions)
            assertThat(pending.remainingMethods).containsExactlyInAnyOrder(OTPType.SMS, OTPType.TOTP)
            assertThat(f.commands).isEmpty()
            assertThat(f.stored.single().appliedFee).isEqualByComparingTo(BigDecimal.ZERO)
            assertThat(f.stored.single().transferMethod).isEqualTo(TransferMethod.INTERNAL)

            suspend fun verify() = f.withdrawService.verifyOTP(
                "token", "customer", pending.withdrawId, OTPType.TOTP, "123456", permissions
            )
            assertThat(verify().status).isEqualTo(WithdrawStatus.DONE)
            assertThrows<OpexException> { verify() }
            assertThat(f.commands.map { it.transferCategory }).containsExactly(
                TransferCategory.WITHDRAW_REQUEST, TransferCategory.INTERNAL_TRANSFER
            )
            val movement = f.commands.last()
            assertThat(movement.sourceWallet.type).isEqualTo(WalletType.CASHOUT)
            assertThat(movement.destWallet.type).isEqualTo(WalletType.MAIN)
            assertThat(movement.destWallet.owner.uuid).isEqualTo(recipient)
            assertThat(movement.amount.amount).isEqualByComparingTo(BigDecimal.TEN)
            assertThat(f.eventOrder).containsExactly("REQUESTED", "deposit", "CREATED", "DONE")
            assertThat(f.depositEvents.single().uuid).isEqualTo(recipient)
            assertThat(f.depositEvents.single().transferMethod).isEqualTo("INTERNAL")
            assertThat(f.withdrawEvents.last().transferCategory).isEqualTo("INTERNAL_TRANSFER")
            assertThat(f.withdrawEvents.last().status).isEqualTo(WithdrawStatus.DONE)
        }
    }

    @Test
    fun `invalid username checksum blocks transfer before user lookup`() = runBlocking<Unit> {
        val f = internalFixture()
        for (username in listOf("01234516", "11111160", "99999955", "12345a15")) {
            assertThrows<OpexException> { f.withdrawService.requestWithdraw(request(address = username), "token") }
        }
        coVerify(exactly = 0) { f.users.findRecipient(any(), any()) }
        assertThat(f.stored).isEmpty()
    }

    @Test
    fun `username checksum accepts zero padded sums and the maximum sum`() = runBlocking<Unit> {
        val f = internalFixture()
        for (username in listOf("00000000", "00000101", "99999954")) {
            coEvery { f.users.findRecipient("token", username) } returns TransferRecipient("receiver", "A", "B")
            assertThat(f.withdrawService.requestWithdraw(request(address = username), "token").status)
                .isEqualTo(WithdrawStatus.REQUESTED)
        }
    }

    @Test
    fun `reserved addresses are internal`() = runBlocking<Unit> {
        val f = internalFixture()
        coEvery { f.addresses.findHolder("token", "shared", "ETH", "unknown") } returns InternalAddress(true, null)
        assertThat(f.withdrawService.isInternalAddress(
            "token", "customer", InternalAddressRequest("shared", "ETH", "unknown")
        )).isTrue()
    }

    @Test
    fun `IRT username transfer requires fiat withdrawal permission and respects gateway maximum`() = runBlocking<Unit> {
        val f = internalFixture()
        val gateway = OffChainGatewayCommand(TransferMethod.INTERNAL, currencySymbol = "IRT", withdrawMax = BigDecimal.ONE)
        coEvery { f.gateways.fetchGateway("ofg", "IRT") } returns gateway
        coEvery { f.currencies.fetchCurrency(any()) } returns f.currency.copy(symbol = "IRT")
        fun fiat() = request().apply { currency = "IRT" }
        val allowed = setOf(Permissions.User.WITHDRAW_FIAT)
        assertThrows<OpexException> { f.withdrawService.requestWithdraw(fiat(), "token", allowed) }
        gateway.withdrawMax = BigDecimal.TEN
        assertThrows<OpexException> {
            f.withdrawService.requestWithdraw(fiat(), "token", setOf(Permissions.User.WITHDRAW_CRYPTO))
        }
        assertThat(f.withdrawService.requestWithdraw(fiat(), "token", allowed).status).isEqualTo(WithdrawStatus.REQUESTED)
    }

    @Test
    fun `external address keeps the gateway fee and waits for admin`() = runBlocking<Unit> {
        val f = internalFixture()
        coEvery { f.addresses.findHolder("token", "external", "ETH", null) } returns InternalAddress(false, null)
        val pending = f.withdrawService.requestWithdraw(request("ong", "external"), "token")
        assertThat(f.stored.single().appliedFee).isEqualByComparingTo(BigDecimal.ONE)
        val result = f.withdrawService.verifyOTP("token", "customer", pending.withdrawId, OTPType.TOTP, "123456")
        assertThat(result.nextAction).isEqualTo(WithdrawNextAction.WAITING_FOR_ADMIN)
        assertThat(f.depositEvents).isEmpty()
    }

    @Test
    fun `invalid username self transfer and wrong permission cannot settle`() = runBlocking<Unit> {
        val f = internalFixture()
        coEvery { f.users.findRecipient("token", "11111106") } returns TransferRecipient("customer", null, null)
        coEvery { f.addresses.findHolder("token", "own", "ETH", null) } returns InternalAddress(true, "customer")
        for (invalid in listOf(request(address = "123"), request(address = "11111106"), request("ong", "own"))) {
            assertThrows<OpexException> { f.withdrawService.requestWithdraw(invalid, "token") }
        }
        assertThrows<OpexException> {
            f.withdrawService.requestWithdraw(request(), "token", setOf(Permissions.User.WITHDRAW_FIAT))
        }
        assertThat(f.stored).isEmpty()
    }

    @Test
    fun `internal address uses its holder at final OTP and credits the system if unassigned`() = runBlocking<Unit> {
        for (holder in listOf("receiver", null)) {
            val f = internalFixture()
            coEvery { f.addresses.findHolder("token", "changed", "ETH", null) } returnsMany
                listOf(InternalAddress(true, "previous"), InternalAddress(true, holder))
            val pending = f.withdrawService.requestWithdraw(request("ong", "changed"), "token")
            val result = f.withdrawService.verifyOTP("token", "customer", pending.withdrawId, OTPType.TOTP, "123456")
            assertThat(result.status).isEqualTo(WithdrawStatus.DONE)
            assertThat(f.depositEvents.single().uuid).isEqualTo(holder ?: "system")
        }
    }

    @Test
    fun `internal withdrawal cannot settle if the address is no longer internal`() = runBlocking<Unit> {
        val f = internalFixture()
        coEvery { f.addresses.findHolder("token", "changed", "ETH", null) } returnsMany
            listOf(InternalAddress(true, "receiver"), InternalAddress(false, null))
        val pending = f.withdrawService.requestWithdraw(request("ong", "changed"), "token")
        assertThrows<OpexException> {
            f.withdrawService.verifyOTP("token", "customer", pending.withdrawId, OTPType.TOTP, "123456")
        }
        assertThat(f.commands).isEmpty()
    }

    @Test
    fun `reward-funded deposits remain deposits and preserve funding reason and movement linkage`() = runBlocking<Unit> {
        val f = Fixture()
        f.depositService.commitPaymentDeposit(PaymentDepositRequest("customer", BigDecimal.TEN, "USDT",
            "reward-claim-1", "Reward payout", TransferMethod.REWARD))
        val command = f.commands.single()
        val event = f.depositEvents.single()
        assertThat(command.transferCategory).isEqualTo(TransferCategory.DEPOSIT)
        assertThat(command.transferMethod).isEqualTo(TransferMethod.REWARD)
        assertThat(command.operationId).isEqualTo(event.depositUuid)
        assertThat(event.depositId).isEqualTo(41)
        assertThat(event.transferMethod).isEqualTo("REWARD")
        assertThat(event.senderPartyId).isEqualTo("system")
        assertThat(event.receiverPartyId).isEqualTo("customer")
        assertThat(event.walletTransactionRef).isEqualTo("wallet-tx")
        assertThat(event.businessReference).isEqualTo("reward-claim-1")
    }

    @Test
    fun `manual deposits preserve acting admin gateway attachment and actual wallets`() = runBlocking<Unit> {
        val f = Fixture()
        coEvery { f.gateway.fetchCurrencyGateway("gateway", "USDT") } returns OffChainGatewayCommand(
            TransferMethod.MANUALLY, currencySymbol = "USDT", gatewayUuid = "gateway")
        f.depositService.depositManually("USDT", "customer", "admin", BigDecimal.TEN,
            ManualTransferRequest("manual-deposit", "Adjustment", "receipt", "gateway"))
        val event = f.depositEvents.single()
        assertThat(event.transferCategory).isEqualTo("DEPOSIT_MANUALLY")
        assertThat(event.transferMethod).isEqualTo("MANUALLY")
        assertThat(event.applicator).isEqualTo("admin")
        assertThat(event.senderPartyId).isEqualTo("admin")
        assertThat(event.gatewayId).isEqualTo("gateway")
        assertThat(event.attachment).isEqualTo("receipt")
        assertThat(f.commands.single().applicator).isEqualTo("admin")
    }

    @Test
    fun `normal chain deposit preserves channel network and transaction reference`() = runBlocking<Unit> {
        val f = Fixture()
        f.depositService.deposit("USDT", "customer", WalletType.MAIN, null, BigDecimal.TEN, "Chain credit",
            "chain-tx", "TRON", null, DepositType.ON_CHAIN, null, null, null, sourceAddress = "chain-source-address")
        val event = f.depositEvents.single()
        assertThat(event.operationType).isEqualTo("ON_CHAIN")
        assertThat(event.network).isEqualTo("TRON")
        assertThat(event.depositRef).isEqualTo("chain-tx")
        assertThat(event.sourceAddress).isEqualTo("chain-source-address")
        assertThat(event.sourceSymbol).isEqualTo("USDT")
        assertThat(event.senderWalletId).isEqualTo("20")
        assertThat(event.receiverWalletId).isEqualTo("10")
    }

    @Test
    fun `manual withdrawal publishes completed lifecycle with real amount and admin`() = runBlocking<Unit> {
        val f = Fixture()
        coEvery { f.gateway.fetchCurrencyGateway("gateway", "USDT") } returns OffChainGatewayCommand(
            TransferMethod.MANUALLY, currencySymbol = "USDT", gatewayUuid = "gateway", withdrawMax = BigDecimal("1000"))
        ManualWithdrawService(f.transferService, f.withdrawals, f.gateway, f.withdrawService, f.transactions)
            .withdrawManually("USDT", "admin", "customer", BigDecimal.TEN,
                ManualTransferRequest("manual-withdraw", "Correction", "receipt", "gateway"))
        val event = f.withdrawEvents.single()
        assertThat(event.status).isEqualTo(WithdrawStatus.DONE)
        assertThat(event.withdrawId).isEqualTo(42)
        assertThat(event.withdrawUuid).isEqualTo(f.commands.single().operationId)
        assertThat(event.transferCategory).isEqualTo("WITHDRAW_MANUALLY")
        assertThat(event.transferMethod).isEqualTo("MANUALLY")
        assertThat(event.destinationAmount).isEqualByComparingTo("10")
        assertThat(event.appliedCustomerFee).isEqualByComparingTo("0")
        assertThat(event.applicator).isEqualTo("admin")
        assertThat(event.requestTransactionId).isNull()
        assertThat(event.finalizedTransactionId).isEqualTo("wallet-tx")
        assertThat(event.counterpartyReferenceId).isEqualTo("manual-withdraw")
        assertThat(event.completionDate).isNotNull()
    }

    @Test
    fun `retrying a manual withdrawal reuses its operation id and does not record it twice`() = runBlocking<Unit> {
        val f = Fixture()
        coEvery { f.gateway.fetchCurrencyGateway("gateway", "USDT") } returns OffChainGatewayCommand(
            TransferMethod.MANUALLY, currencySymbol = "USDT", gatewayUuid = "gateway", withdrawMax = BigDecimal("1000"))
        val service = ManualWithdrawService(f.transferService, f.withdrawals, f.gateway, f.withdrawService, f.transactions)
        val request = ManualTransferRequest("manual-withdraw", "Correction", "receipt", "gateway")
        val first = service.withdrawManually("USDT", "admin", "customer", BigDecimal.TEN, request)
        val firstId = f.commands.single().operationId
        coEvery { f.transactions.findTransactionByTransferRef("manual-withdraw") } returns PersistedTransaction(1,
            mockk { every { operationId } returns firstId })

        val retried = service.withdrawManually("USDT", "admin", "customer", BigDecimal.TEN, request)

        assertThat(f.commands.map { it.operationId }).containsExactly(firstId, firstId)
        assertThat(retried.amount).isEqualTo(first.amount)
        assertThat(f.withdrawEvents).hasSize(1)
        coVerify(exactly = 1) { f.withdrawals.persist(any()) }
    }

    @Test
    fun `normal completed withdrawal retains hold payout and fee assessment references`() = runBlocking<Unit> {
        val f = Fixture()
        coEvery { f.withdrawals.findByWithdrawUuid("withdraw-1") } returns Withdraw(withdrawId = 42,
            withdrawUuid = "withdraw-1", ownerUuid = "customer", currency = "USDT", wallet = 11,
            amount = BigDecimal("100"), appliedFee = BigDecimal.ONE, requestTransaction = "hold-tx",
            status = WithdrawStatus.ACCEPTED, withdrawType = WithdrawType.OFF_CHAIN,
            transferMethod = TransferMethod.SHEBA, gatewayUuid = "gateway", destAddress = "account", destSymbol = "USDT")
        f.withdrawService.doneWithdraw(WithdrawDoneCommand("withdraw-1", BigDecimal("100"), "payout-ref", "Paid", "receipt", "admin"))
        val event = f.withdrawEvents.single()
        assertThat(event.amount).isEqualByComparingTo("101")
        assertThat(event.principalAmount).isEqualByComparingTo("100")
        assertThat(event.appliedCustomerFee).isEqualByComparingTo("1")
        assertThat(event.transferMethod).isEqualTo("SHEBA")
        assertThat(event.gatewayId).isEqualTo("gateway")
        assertThat(event.requestTransactionId).isEqualTo("hold-tx")
        assertThat(event.finalizedTransactionId).isEqualTo("wallet-tx")
        assertThat(event.applicator).isEqualTo("admin")
        assertThat(event.counterpartyReferenceId).isEqualTo("payout-ref")
        assertThat(f.commands.single().operationId).isEqualTo("withdraw-1")
    }

    @Test
    fun `a customer request paid by hand is not published as a manual withdrawal`() = runBlocking<Unit> {
        val f = Fixture()
        coEvery { f.withdrawals.findByWithdrawUuid("withdraw-1") } returns Withdraw(withdrawId = 42,
            withdrawUuid = "withdraw-1", ownerUuid = "customer", currency = "USDT", wallet = 11,
            amount = BigDecimal("100"), appliedFee = BigDecimal.ZERO, requestTransaction = "hold-tx",
            status = WithdrawStatus.ACCEPTED, withdrawType = WithdrawType.OFF_CHAIN,
            transferMethod = TransferMethod.MANUALLY, gatewayUuid = "gateway", destAddress = "account", destSymbol = "USDT")
        f.withdrawService.doneWithdraw(WithdrawDoneCommand("withdraw-1", BigDecimal("100"), "payout-ref", "Paid", null, "admin"))
        val event = f.withdrawEvents.single()
        assertThat(event.transferCategory).isEqualTo("WITHDRAW_ACCEPT")
        assertThat(event.transferMethod).isEqualTo("MANUALLY")
    }
}
