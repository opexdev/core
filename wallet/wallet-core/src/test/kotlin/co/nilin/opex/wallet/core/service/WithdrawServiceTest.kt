package co.nilin.opex.wallet.core.service

import co.nilin.opex.common.OpexError
import co.nilin.opex.common.security.Permissions
import co.nilin.opex.utility.error.data.OpexException
import co.nilin.opex.wallet.core.inout.*
import co.nilin.opex.wallet.core.inout.otp.OTPReceiver
import co.nilin.opex.wallet.core.inout.otp.OTPResultType
import co.nilin.opex.wallet.core.inout.otp.OTPType
import co.nilin.opex.wallet.core.inout.otp.OTPVerifyResponse
import co.nilin.opex.wallet.core.inout.otp.TempOtpResponse
import co.nilin.opex.wallet.core.inout.otp.TotpStatus
import co.nilin.opex.wallet.core.inout.profile.Profile
import co.nilin.opex.wallet.core.model.*
import co.nilin.opex.wallet.core.model.WithdrawType
import co.nilin.opex.wallet.core.spi.*
import io.micrometer.core.instrument.MeterRegistry
import io.mockk.*
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.time.LocalDateTime
import java.util.*

class WithdrawServiceTest {
    private val actionLimitService = mockk<ActionLimitService>(relaxed = true)
    private val withdrawPersister = mockk<WithdrawPersister>()
    private val walletManager = mockk<WalletManager>()
    private val walletOwnerManager = mockk<WalletOwnerManager>()
    private val currencyService = mockk<CurrencyServiceManager>()
    private val transferManager = mockk<TransferManager>()
    private val meterRegistry = mockk<MeterRegistry>()
    private val gatewayService = mockk<GatewayService>()
    private val precisionService = mockk<PrecisionService>()
    private val withdrawRequestEventSubmitter = mockk<WithdrawRequestEventSubmitter>(relaxed = true)
    private val accountingTransactionEventSubmitter = mockk<AccountingTransactionEventSubmitter>(relaxed = true)

    private val otpProxy = mockk<OtpProxy>()
    private val profileProxy = mockk<ProfileProxy>()
    private val withdrawOtpPersister = mockk<WithdrawOtpPersister>()
    private val gatewayPersister = mockk<GatewayPersister>()

    private lateinit var withdrawService: WithdrawService

    companion object {
        private const val USER_UUID = "user-uuid-123"
        private const val SYSTEM_UUID = "system-uuid"
        private const val TOKEN = "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiJ1c2VySWQiLCJyb2xlcyI6WyJVU0VSIl19.signature" +
                ""
        private const val CURRENCY = "BTC"
        private const val DEST_ADDRESS = "0x123456789"
        private const val DEST_NETWORK = "ETH"
        private const val DEST_SYMBOL = "BTC"
        private const val MOBILE = "09120000000"
        private const val EMAIL = "user@example.com"
        private const val VALID_OTP = "123456"
        private const val INVALID_OTP = "000000"
        private const val WITHDRAW_UUID = "1L"
        private const val WALLET_ID = 100L
        private val WITHDRAW_AMOUNT = BigDecimal("1.0")
        private val WITHDRAW_FEE = BigDecimal("0.001")
        private val MIN_AMOUNT = BigDecimal("0.01")
        private val MAX_AMOUNT = BigDecimal("10.0")
        private const val DECIMAL = 6

        private fun createCurrency() =
            CurrencyCommand("BTC", UUID.randomUUID().toString(), "Bitcoin", BigDecimal.valueOf(0.0001))

        private fun createOwner() = WalletOwner(1L, USER_UUID, "User", "registered", true, true, true)

        private fun createSystemOwner() = WalletOwner(2L, SYSTEM_UUID, "System", "registered", true, true, true)

        private fun createWallet(owner: WalletOwner, type: WalletType, balance: BigDecimal = BigDecimal.TEN) =
            Wallet(WALLET_ID, owner, Amount(createCurrency(), balance), createCurrency(), type, 1)

        private fun createWithdrawCommand(
            amount: BigDecimal = WITHDRAW_AMOUNT,
            gatewayUuid: String? = "gateway-uuid"
        ) = WithdrawCommand(
            uuid = USER_UUID,
            currency = CURRENCY,
            amount = amount,
            destAddress = DEST_ADDRESS,
            destSymbol = DEST_SYMBOL,
            destNetwork = DEST_NETWORK,
            gatewayUuid = gatewayUuid,
            withdrawType = WithdrawType.ON_CHAIN,
            destNote = "test",
            transferMethod = TransferMethod.EXCHANGE,
        )

        private fun createWithdraw(status: WithdrawStatus = WithdrawStatus.REQUESTED) = Withdraw(
            withdrawId = 1L,
            withdrawUuid = WITHDRAW_UUID,
            ownerUuid = USER_UUID,
            currency = CURRENCY,
            wallet = WALLET_ID,
            amount = WITHDRAW_AMOUNT,
            appliedFee = WITHDRAW_FEE,
            destSymbol = DEST_SYMBOL,
            destAddress = DEST_ADDRESS,
            destNetwork = DEST_NETWORK,
            createDate = LocalDateTime.now(),
            status = status,
            withdrawType = WithdrawType.ON_CHAIN,
            otpRequired = 2
        )

        private fun createGatewayData() = GatewayData(
            isEnabled = true,
            fee = WITHDRAW_FEE,
            minimum = MIN_AMOUNT,
            maximum = MAX_AMOUNT
        )

        private fun createProfile() = Profile(
            mobile = MOBILE,
            email = EMAIL
        )
    }

    @BeforeEach
    fun setup() {
        clearAllMocks()
        coEvery { actionLimitService.validateActionLimit(any()) } returns Unit
        coEvery { actionLimitService.consumeActionLimit(any(), any()) } returns Unit
        coEvery { profileProxy.withdrawMethods(TOKEN) } returns setOf(OTPType.SMS, OTPType.EMAIL)
        coEvery { withdrawPersister.findByWithdrawUuid(WITHDRAW_UUID) } returns createWithdraw()
        coEvery { withdrawPersister.lockByWithdrawUuid(any()) } coAnswers {
            withdrawPersister.findByWithdrawUuid(firstArg())
        }
        coEvery { gatewayPersister.getWithdrawData(any(), any()) } returns createGatewayData()
        coEvery { withdrawOtpPersister.findByWithdrawUuid(WITHDRAW_UUID) } returns emptyList()
        withdrawService = spyk(
            WithdrawService(
                withdrawPersister = withdrawPersister,
                walletManager = walletManager,
                walletOwnerManager = walletOwnerManager,
                currencyService = currencyService,
                transferManager = transferManager,
                meterRegistry = meterRegistry,
                gatewayService = gatewayService,
                precisionService = precisionService,
                withdrawRequestEventSubmitter = withdrawRequestEventSubmitter,
                otpProxy = otpProxy,
                profileProxy = profileProxy,
                withdrawOtpPersister = withdrawOtpPersister,
                bcGatewayProxy = gatewayPersister,
                systemUuid = SYSTEM_UUID,
                bankAccountValidation = false, actionLimitService = actionLimitService
            )
        )
    }

    @Nested
    inner class RequestWithdrawTests {

        @Test
        fun `should throw CurrencyNotFound when currency does not exist`() = runBlocking {
            val command = createWithdrawCommand()
            coEvery { precisionService.validatePrecision(any(), any()) } returns Unit
            coEvery { gatewayService.fetchGateway(any(), any()) } returns OnChainGatewayCommand(
                currencySymbol = CURRENCY,
                implementationSymbol = DEST_SYMBOL,
                chain = DEST_NETWORK,
                decimal = DECIMAL,
                isWithdrawActive = true,
                withdrawAllowed = true,
                withdrawFee = WITHDRAW_FEE,
                withdrawMin = MIN_AMOUNT,
                withdrawMax = MAX_AMOUNT
            )
            coEvery { currencyService.fetchCurrency(any()) } returns null
            coEvery {
                gatewayPersister.getAddressRegex(DEST_NETWORK)
            } returns ".*"
            val ex = Assertions.assertThrows(OpexException::class.java) {
                runBlocking { withdrawService.requestWithdraw(command, TOKEN) }
            }

            Assertions.assertEquals(OpexError.CurrencyNotFound, ex.error)
        }

        @Test
        fun `should throw WalletOwnerNotFound when owner does not exist`() = runBlocking {
            val command = createWithdrawCommand()
            coEvery { precisionService.validatePrecision(any(), any()) } returns Unit
            coEvery { gatewayService.fetchGateway(any(), any()) } returns OnChainGatewayCommand(
                currencySymbol = CURRENCY,
                implementationSymbol = DEST_SYMBOL,
                chain = DEST_NETWORK,
                decimal = DECIMAL,
                isWithdrawActive = true,
                withdrawAllowed = true,
                withdrawFee = WITHDRAW_FEE,
                withdrawMin = MIN_AMOUNT,
                withdrawMax = MAX_AMOUNT
            )
            coEvery { currencyService.fetchCurrency(any()) } returns createCurrency()
            coEvery { walletOwnerManager.findWalletOwner(USER_UUID) } returns null
            coEvery {
                gatewayPersister.getAddressRegex(DEST_NETWORK)
            } returns ".*"

            val ex = Assertions.assertThrows(OpexException::class.java) {
                runBlocking { withdrawService.requestWithdraw(command, TOKEN) }
            }

            Assertions.assertEquals(OpexError.WalletOwnerNotFound, ex.error)
        }

        @Test
        fun `should throw GatewayNotFount when gateway data is null`() = runBlocking {
            val command = createWithdrawCommand()
            val owner = createOwner()
            val currency = createCurrency()

            coEvery { precisionService.validatePrecision(any(), any()) } returns Unit
            coEvery { currencyService.fetchCurrency(any()) } returns currency
            coEvery { walletOwnerManager.findWalletOwner(USER_UUID) } returns owner
            coEvery {
                walletManager.findWalletByOwnerAndCurrencyAndType(
                    owner,
                    WalletType.MAIN,
                    currency
                )
            } returns createWallet(owner, WalletType.MAIN)
            coEvery {
                walletManager.findWalletByOwnerAndCurrencyAndType(
                    owner,
                    WalletType.CASHOUT,
                    currency
                )
            } returns createWallet(owner, WalletType.CASHOUT)
            coEvery { gatewayService.fetchGateway(any(), any()) } returns null

            val ex = Assertions.assertThrows(OpexException::class.java) {
                runBlocking { withdrawService.requestWithdraw(command, TOKEN) }
            }

            Assertions.assertEquals(OpexError.GatewayNotFount, ex.error)
        }

        @Test
        fun `should throw WithdrawNotAllowed when gateway is disabled`() = runBlocking {
            val command = createWithdrawCommand()
            val owner = createOwner()
            val currency = createCurrency()
            val gatewayData = createGatewayData().copy(isEnabled = false)

            coEvery { precisionService.validatePrecision(any(), any()) } returns Unit
            coEvery { currencyService.fetchCurrency(any()) } returns currency
            coEvery { walletOwnerManager.findWalletOwner(USER_UUID) } returns owner
            coEvery {
                walletManager.findWalletByOwnerAndCurrencyAndType(
                    owner,
                    WalletType.MAIN,
                    currency
                )
            } returns createWallet(owner, WalletType.MAIN)
            coEvery {
                walletManager.findWalletByOwnerAndCurrencyAndType(
                    owner,
                    WalletType.CASHOUT,
                    currency
                )
            } returns createWallet(owner, WalletType.CASHOUT)
            coEvery { gatewayService.fetchGateway(any(), any()) } returns OnChainGatewayCommand(
                currencySymbol = CURRENCY,
                implementationSymbol = DEST_SYMBOL,
                chain = DEST_NETWORK,
                decimal = DECIMAL,
                isWithdrawActive = false,
                withdrawAllowed = false,
                withdrawFee = gatewayData.fee,
                withdrawMin = gatewayData.minimum,
                withdrawMax = gatewayData.maximum
            )

            val ex = Assertions.assertThrows(OpexException::class.java) {
                runBlocking { withdrawService.requestWithdraw(command, TOKEN) }
            }

            Assertions.assertEquals(OpexError.WithdrawNotAllowed, ex.error)
        }

        @Test
        fun `should throw WithdrawAmountExceedsWalletBalance when insufficient balance`() = runBlocking {
            val command = createWithdrawCommand(amount = BigDecimal("100"))
            val owner = createOwner()
            val currency = createCurrency()
            val wallet = createWallet(owner, WalletType.MAIN, BigDecimal.ONE)

            coEvery { precisionService.validatePrecision(any(), any()) } returns Unit
            coEvery { currencyService.fetchCurrency(any()) } returns currency
            coEvery { walletOwnerManager.findWalletOwner(USER_UUID) } returns owner
            coEvery {
                walletManager.findWalletByOwnerAndCurrencyAndType(
                    owner,
                    WalletType.MAIN,
                    currency
                )
            } returns wallet
            coEvery {
                walletManager.findWalletByOwnerAndCurrencyAndType(
                    owner,
                    WalletType.CASHOUT,
                    currency
                )
            } returns createWallet(owner, WalletType.CASHOUT)
            coEvery { gatewayService.fetchGateway(any(), any()) } returns OnChainGatewayCommand(
                currencySymbol = CURRENCY,
                implementationSymbol = DEST_SYMBOL,
                chain = DEST_NETWORK,
                decimal = DECIMAL,
                isWithdrawActive = true,
                withdrawAllowed = true,
                withdrawFee = WITHDRAW_FEE,
                withdrawMin = MIN_AMOUNT,
                withdrawMax = MAX_AMOUNT
            )
            coEvery {
                gatewayPersister.getAddressRegex(DEST_NETWORK)
            } returns ".*"

            val ex = Assertions.assertThrows(OpexException::class.java) {
                runBlocking { withdrawService.requestWithdraw(command, TOKEN) }
            }

            Assertions.assertEquals(OpexError.WithdrawAmountExceedsWalletBalance, ex.error)
        }

        @Test
        fun `should throw WithdrawAmountLessThanMinimum when amount is too small`() = runBlocking {
            val command = createWithdrawCommand(amount = BigDecimal("0.001"))
            val owner = createOwner()
            val currency = createCurrency()

            coEvery { precisionService.validatePrecision(any(), any()) } returns Unit
            coEvery { currencyService.fetchCurrency(any()) } returns currency
            coEvery { walletOwnerManager.findWalletOwner(USER_UUID) } returns owner
            coEvery {
                walletManager.findWalletByOwnerAndCurrencyAndType(
                    owner,
                    WalletType.MAIN,
                    currency
                )
            } returns createWallet(owner, WalletType.MAIN)
            coEvery {
                walletManager.findWalletByOwnerAndCurrencyAndType(
                    owner,
                    WalletType.CASHOUT,
                    currency
                )
            } returns createWallet(owner, WalletType.CASHOUT)
            coEvery { gatewayService.fetchGateway(any(), any()) } returns OnChainGatewayCommand(
                currencySymbol = CURRENCY,
                implementationSymbol = DEST_SYMBOL,
                chain = DEST_NETWORK,
                decimal = DECIMAL,
                isWithdrawActive = true,
                withdrawAllowed = true,
                withdrawFee = WITHDRAW_FEE,
                withdrawMin = MIN_AMOUNT,
                withdrawMax = MAX_AMOUNT
            )
            coEvery {
                gatewayPersister.getAddressRegex(DEST_NETWORK)
            } returns ".*"

            val ex = Assertions.assertThrows(OpexException::class.java) {
                runBlocking { withdrawService.requestWithdraw(command, TOKEN) }
            }

            Assertions.assertEquals(OpexError.WithdrawAmountLessThanMinimum, ex.error)
        }

        @Test
        fun `should throw WithdrawAmountGreaterThanMaximum when amount exceeds maximum`() = runBlocking {
            val command = createWithdrawCommand(amount = BigDecimal("100"))
            val owner = createOwner()
            val currency = createCurrency()

            coEvery { precisionService.validatePrecision(any(), any()) } returns Unit
            coEvery { currencyService.fetchCurrency(any()) } returns currency
            coEvery { walletOwnerManager.findWalletOwner(USER_UUID) } returns owner
            coEvery {
                walletManager.findWalletByOwnerAndCurrencyAndType(
                    owner,
                    WalletType.MAIN,
                    currency
                )
            } returns createWallet(owner, WalletType.MAIN, BigDecimal("1000"))
            coEvery {
                walletManager.findWalletByOwnerAndCurrencyAndType(
                    owner,
                    WalletType.CASHOUT,
                    currency
                )
            } returns createWallet(owner, WalletType.CASHOUT)
            coEvery { gatewayService.fetchGateway(any(), any()) } returns OnChainGatewayCommand(
                currencySymbol = CURRENCY,
                implementationSymbol = DEST_SYMBOL,
                chain = DEST_NETWORK,
                decimal = DECIMAL,
                isWithdrawActive = true,
                withdrawAllowed = true,
                withdrawFee = WITHDRAW_FEE,
                withdrawMin = MIN_AMOUNT,
                withdrawMax = MAX_AMOUNT
            )
            coEvery {
                gatewayPersister.getAddressRegex(DEST_NETWORK)
            } returns ".*"

            val ex = Assertions.assertThrows(OpexException::class.java) {
                runBlocking { withdrawService.requestWithdraw(command, TOKEN) }
            }

            Assertions.assertEquals(OpexError.WithdrawAmountGreaterThanMaximum, ex.error)
        }

        @Test
        fun `should reject a user withdrawal without configured methods`() = runBlocking {
            val command = createWithdrawCommand()
            val owner = createOwner()
            val currency = createCurrency()
            val withdraw = createWithdraw()

            coEvery { precisionService.validatePrecision(any(), any()) } returns Unit
            coEvery { currencyService.fetchCurrency(any()) } returns currency
            coEvery { walletOwnerManager.findWalletOwner(USER_UUID) } returns owner
            coEvery {
                walletManager.findWalletByOwnerAndCurrencyAndType(
                    owner,
                    WalletType.MAIN,
                    currency
                )
            } returns createWallet(owner, WalletType.MAIN)
            coEvery {
                walletManager.findWalletByOwnerAndCurrencyAndType(
                    owner,
                    WalletType.CASHOUT,
                    currency
                )
            } returns createWallet(owner, WalletType.CASHOUT)
            coEvery { gatewayService.fetchGateway(any(), any()) } returns OnChainGatewayCommand(
                currencySymbol = CURRENCY,
                implementationSymbol = DEST_SYMBOL,
                chain = DEST_NETWORK,
                decimal = DECIMAL,
                isWithdrawActive = true,
                withdrawAllowed = true,
                withdrawFee = WITHDRAW_FEE,
                withdrawMin = MIN_AMOUNT,
                withdrawMax = MAX_AMOUNT
            )
            coEvery { withdrawPersister.persist(any()) } returns withdraw
            coEvery { withdrawPersister.findByWithdrawUuid(any()) } returns withdraw
            coEvery { transferManager.transfer(any()) } returns TransferResultDetailed(mockk(relaxed = true), "tx-test")
            coEvery {
                gatewayPersister.getAddressRegex(DEST_NETWORK)
            } returns ".*"

            coEvery { profileProxy.withdrawMethods(TOKEN) } returns emptySet()
            val ex = Assertions.assertThrows(OpexException::class.java) {
                runBlocking { withdrawService.requestWithdraw(command, TOKEN) }
            }
            Assertions.assertEquals(OpexError.OTPRequired, ex.error)
            coVerify(exactly = 0) { withdrawPersister.persist(any()) }
        }

        @Test
        fun `should create withdraw request with OTP requirement`() = runBlocking {
            withdrawService = WithdrawService(
                withdrawPersister, walletManager, walletOwnerManager, currencyService,
                transferManager, meterRegistry, gatewayService, precisionService,
                withdrawRequestEventSubmitter, null, otpProxy, profileProxy,
                withdrawOtpPersister, gatewayPersister, SYSTEM_UUID,
                bankAccountValidation = false, actionLimitService = actionLimitService
            )

            val command = createWithdrawCommand()
            val owner = createOwner()
            val currency = createCurrency()
            val withdraw = createWithdraw()

            coEvery { precisionService.validatePrecision(any(), any()) } returns Unit
            coEvery { currencyService.fetchCurrency(any()) } returns currency
            coEvery { walletOwnerManager.findWalletOwner(USER_UUID) } returns owner
            coEvery {
                walletManager.findWalletByOwnerAndCurrencyAndType(
                    owner,
                    WalletType.MAIN,
                    currency
                )
            } returns createWallet(owner, WalletType.MAIN)
            coEvery {
                walletManager.findWalletByOwnerAndCurrencyAndType(
                    owner,
                    WalletType.CASHOUT,
                    currency
                )
            } returns createWallet(owner, WalletType.CASHOUT)
            coEvery { gatewayService.fetchGateway(any(), any()) } returns OnChainGatewayCommand(
                currencySymbol = CURRENCY,
                implementationSymbol = DEST_SYMBOL,
                chain = DEST_NETWORK,
                decimal = DECIMAL,
                isWithdrawActive = true,
                withdrawAllowed = true,
                withdrawFee = WITHDRAW_FEE,
                withdrawMin = MIN_AMOUNT,
                withdrawMax = MAX_AMOUNT
            )
            coEvery { withdrawPersister.persist(any()) } returns withdraw
            coEvery {
                gatewayPersister.getAddressRegex(DEST_NETWORK)
            } returns ".*"

            val result = withdrawService.requestWithdraw(command, TOKEN)

            Assertions.assertEquals(WITHDRAW_UUID, result.withdrawId)
            Assertions.assertEquals(WithdrawStatus.REQUESTED, result.status)
            Assertions.assertEquals(WithdrawNextAction.OTP_MOBILE, result.nextAction)
        }
    }

    @Nested
    inner class RequestOTPTests {

        @Test
        fun `TOTP request checks enrollment without sending or verifying a code`() = runBlocking {
            val withdraw = createWithdraw().copy(otpRequired = 1)
            coEvery { profileProxy.withdrawMethods(TOKEN) } returns setOf(OTPType.TOTP)
            coEvery { withdrawPersister.findByWithdrawUuid(WITHDRAW_UUID) } returns withdraw
            val label = "Opex : $EMAIL"
            coEvery { otpProxy.totpStatus(USER_UUID) } returnsMany listOf(
                TotpStatus(true, false), TotpStatus(true, true, label)
            )
            val error = Assertions.assertThrows(OpexException::class.java) {
                runBlocking { withdrawService.requestOTP(TOKEN, USER_UUID, WITHDRAW_UUID, OTPType.TOTP) }
            }
            Assertions.assertEquals(OpexError.TOTPSetupIncomplete, error.error)
            val result = withdrawService.requestOTP(TOKEN, USER_UUID, WITHDRAW_UUID, OTPType.TOTP)
            Assertions.assertNull(result.otp)
            Assertions.assertEquals(OTPReceiver(label, OTPType.TOTP), result.otpReceiver)
            coVerify(exactly = 0) { otpProxy.requestOTP(any()) }
            coVerify(exactly = 0) { otpProxy.verifyTotp(any(), any()) }
        }

        @Test
        fun `should throw WithdrawNotFound when withdraw does not exist`() = runBlocking {
            coEvery { withdrawPersister.findByWithdrawUuid(WITHDRAW_UUID) } returns null
            coEvery {
                gatewayPersister.getAddressRegex(DEST_NETWORK)
            } returns ".*"

            val ex = Assertions.assertThrows(OpexException::class.java) {
                runBlocking { withdrawService.requestOTP(TOKEN, USER_UUID, WITHDRAW_UUID, OTPType.SMS) }
            }

            Assertions.assertEquals(OpexError.WithdrawNotFound, ex.error)
        }

        @Test
        fun `should throw Forbidden when user does not own withdraw`() = runBlocking {
            val withdraw = createWithdraw().copy(ownerUuid = "different-user")
            coEvery { withdrawPersister.findByWithdrawUuid(WITHDRAW_UUID) } returns withdraw

            val ex = Assertions.assertThrows(OpexException::class.java) {
                runBlocking { withdrawService.requestOTP(TOKEN, USER_UUID, WITHDRAW_UUID, OTPType.SMS) }
            }

            Assertions.assertEquals(OpexError.Forbidden, ex.error)
        }

        @Test
        fun `should throw PermissionDenied on otp and cancel when permission of the withdraw type is missing`() {
            val withdraw = createWithdraw().apply { withdrawType = WithdrawType.ON_CHAIN }
            coEvery { withdrawPersister.findByWithdrawUuid(WITHDRAW_UUID) } returns withdraw
            coEvery { withdrawPersister.lockByWithdrawUuid(WITHDRAW_UUID) } returns withdraw
            val fiatOnly = setOf(Permissions.User.WITHDRAW_FIAT)

            listOf<suspend () -> Any>(
                { withdrawService.requestOTP(TOKEN, USER_UUID, WITHDRAW_UUID, OTPType.SMS, fiatOnly) },
                { withdrawService.verifyOTP(TOKEN, USER_UUID, WITHDRAW_UUID, OTPType.SMS, VALID_OTP, fiatOnly) },
                { withdrawService.cancelWithdraw(USER_UUID, WITHDRAW_UUID, fiatOnly) }
            ).forEach { action ->
                val ex = Assertions.assertThrows(OpexException::class.java) { runBlocking { action() } }
                Assertions.assertEquals(OpexError.PermissionDenied, ex.error)
            }
        }

        @Test
        fun `should throw OTPCannotBeRequested when withdraw status is not REQUESTED`() = runBlocking {
            val withdraw = createWithdraw(WithdrawStatus.ACCEPTED)
            coEvery { withdrawPersister.findByWithdrawUuid(WITHDRAW_UUID) } returns withdraw

            val ex = Assertions.assertThrows(OpexException::class.java) {
                runBlocking { withdrawService.requestOTP(TOKEN, USER_UUID, WITHDRAW_UUID, OTPType.SMS) }
            }

            Assertions.assertEquals(OpexError.OTPCannotBeRequested, ex.error)
        }

        @Test
        fun `should throw OTPAlreadyRequested when OTP already exists for type`() = runBlocking {
            val withdraw = createWithdraw()
            val existingOtp = WithdrawOtp(WITHDRAW_UUID, "trace-123", OTPType.SMS, LocalDateTime.now())

            coEvery { withdrawPersister.findByWithdrawUuid(WITHDRAW_UUID) } returns withdraw
            coEvery { withdrawOtpPersister.findByWithdrawUuid(WITHDRAW_UUID) } returns listOf(existingOtp)

            val ex = Assertions.assertThrows(OpexException::class.java) {
                runBlocking { withdrawService.requestOTP(TOKEN, USER_UUID, WITHDRAW_UUID, OTPType.SMS) }
            }

            Assertions.assertEquals(OpexError.OTPAlreadyRequested, ex.error)
        }

        @Test
        fun `should throw WithdrawRequestExpired when request otp after ten minute`() = runBlocking {
            val withdraw = createWithdraw().apply { createDate = LocalDateTime.now().minusMinutes(11) }

            coEvery { withdrawPersister.findByWithdrawUuid(WITHDRAW_UUID) } returns withdraw
            coEvery { withdrawOtpPersister.findByWithdrawUuid(WITHDRAW_UUID) } returns listOf()

            val ex = Assertions.assertThrows(OpexException::class.java) {
                runBlocking { withdrawService.requestOTP(TOKEN, USER_UUID, WITHDRAW_UUID, OTPType.SMS) }
            }

            Assertions.assertEquals(OpexError.WithdrawRequestExpired, ex.error)
        }

        @Test
        fun `should request SMS OTP successfully`() = runBlocking {
            val withdraw = createWithdraw()
            val profile = createProfile()
            val otpResponse = TempOtpResponse(VALID_OTP)

            coEvery { withdrawPersister.findByWithdrawUuid(WITHDRAW_UUID) } returns withdraw
            coEvery { withdrawOtpPersister.findByWithdrawUuid(WITHDRAW_UUID) } returns emptyList()
            coEvery { profileProxy.getProfile(TOKEN) } returns profile
            coEvery { otpProxy.requestOTP(any()) } returns otpResponse

            val result = withdrawService.requestOTP(TOKEN, USER_UUID, WITHDRAW_UUID, OTPType.SMS)

            Assertions.assertEquals(VALID_OTP, result.otp)
            Assertions.assertEquals(OTPReceiver(MOBILE, OTPType.SMS), result.otpReceiver)
            coVerify { otpProxy.requestOTP(match { it.userId == USER_UUID && it.action == "WITHDRAW:$WITHDRAW_UUID" && it.receivers.single().receiver == MOBILE }) }
        }

        @Test
        fun `should request EMAIL OTP successfully`() = runBlocking {
            val withdraw = createWithdraw()
            val profile = createProfile()
            val otpResponse = TempOtpResponse(VALID_OTP)

            coEvery { withdrawPersister.findByWithdrawUuid(WITHDRAW_UUID) } returns withdraw
            coEvery { withdrawOtpPersister.findByWithdrawUuid(WITHDRAW_UUID) } returns emptyList()
            coEvery { profileProxy.getProfile(TOKEN) } returns profile
            coEvery { otpProxy.requestOTP(any()) } returns otpResponse

            val result = withdrawService.requestOTP(TOKEN, USER_UUID, WITHDRAW_UUID, OTPType.EMAIL)

            Assertions.assertEquals(VALID_OTP, result.otp)
            Assertions.assertEquals(OTPReceiver(EMAIL, OTPType.EMAIL), result.otpReceiver)
            coVerify { otpProxy.requestOTP(match { it.userId == USER_UUID && it.action == "WITHDRAW:$WITHDRAW_UUID" && it.receivers.single().receiver == EMAIL }) }
        }
    }

    @Nested
    inner class VerifyOTPTests {

        @Test
        fun `request and verification both use current profile methods`() = runBlocking {
            val legacy = createWithdraw()
            coEvery { profileProxy.getProfile(TOKEN) } returns createProfile()
            coEvery { otpProxy.verifyOTP(any()) } returns OTPVerifyResponse(true, OTPResultType.VALID, "trace")
            coEvery { withdrawOtpPersister.save(any()) } returns Unit
            coEvery { withdrawPersister.findByWithdrawUuid(WITHDRAW_UUID) } returns legacy
            coEvery { withdrawPersister.lockByWithdrawUuid(WITHDRAW_UUID) } returns legacy
            coEvery { otpProxy.requestOTP(any()) } returns TempOtpResponse(VALID_OTP)
            withdrawService.requestOTP(TOKEN, USER_UUID, WITHDRAW_UUID, OTPType.SMS)
            val result = withdrawService.verifyOTP(TOKEN, USER_UUID, WITHDRAW_UUID, OTPType.SMS, VALID_OTP)
            Assertions.assertEquals(setOf(OTPType.EMAIL), result.remainingMethods)
            coVerify(exactly = 2) { profileProxy.withdrawMethods(TOKEN) }
        }

        @Test
        fun `TOTP is verified directly against the owner using current methods`() = runBlocking {
            val withdraw = createWithdraw()
            coEvery { profileProxy.withdrawMethods(TOKEN) } returns setOf(OTPType.TOTP, OTPType.EMAIL)
            coEvery { withdrawPersister.lockByWithdrawUuid(WITHDRAW_UUID) } returns withdraw
            coEvery { otpProxy.verifyTotp(USER_UUID, VALID_OTP) } returns true
            coEvery { withdrawOtpPersister.save(any()) } returns Unit
            val result = withdrawService.verifyOTP(TOKEN, USER_UUID, WITHDRAW_UUID, OTPType.TOTP, VALID_OTP)
            Assertions.assertEquals(setOf(OTPType.EMAIL), result.remainingMethods)
            coVerify { profileProxy.withdrawMethods(TOKEN) }
        }

        @Test
        fun `reject wrong owner unselected expired duplicate and completed confirmations before verifying`() {
            val withdraw = createWithdraw()
            fun reject(expected: OpexError, user: String = USER_UUID, method: OTPType = OTPType.SMS) {
                val ex = Assertions.assertThrows(OpexException::class.java) {
                    runBlocking { withdrawService.verifyOTP(TOKEN, user, WITHDRAW_UUID, method, VALID_OTP) }
                }
                Assertions.assertEquals(expected, ex.error)
            }
            reject(OpexError.Forbidden, "other")
            reject(OpexError.InvalidOTPType, method = OTPType.TOTP)
            coEvery { withdrawPersister.lockByWithdrawUuid(WITHDRAW_UUID) } returns withdraw.copy(createDate = LocalDateTime.now().minusMinutes(11))
            reject(OpexError.WithdrawRequestExpired)
            coEvery { withdrawPersister.lockByWithdrawUuid(WITHDRAW_UUID) } returns withdraw.copy(status = WithdrawStatus.CREATED)
            reject(OpexError.OTPCannotBeRequested)
            coEvery { withdrawPersister.lockByWithdrawUuid(WITHDRAW_UUID) } returns withdraw
            coEvery { withdrawOtpPersister.findByWithdrawUuid(WITHDRAW_UUID) } returns listOf(WithdrawOtp(WITHDRAW_UUID, "used", OTPType.SMS))
            reject(OpexError.OTPAlreadyRequested)
            coVerify(exactly = 0) { otpProxy.verifyOTP(any()) }
        }


        @Test
        fun `should throw InvalidOTP when OTP verification fails`() = runBlocking {
            withdrawService = WithdrawService(
                withdrawPersister, walletManager, walletOwnerManager, currencyService,
                transferManager, meterRegistry, gatewayService, precisionService,
                withdrawRequestEventSubmitter, null, otpProxy, profileProxy,
                withdrawOtpPersister, gatewayPersister, SYSTEM_UUID,
                bankAccountValidation = false, actionLimitService = actionLimitService
            )

            val profile = createProfile()
            coEvery { profileProxy.getProfile(TOKEN) } returns profile
            coEvery { otpProxy.verifyOTP(any()) } returns OTPVerifyResponse(false, OTPResultType.INVALID, "trace-123")

            val ex = Assertions.assertThrows(OpexException::class.java) {
                runBlocking { withdrawService.verifyOTP(TOKEN, USER_UUID, WITHDRAW_UUID, OTPType.SMS, INVALID_OTP) }
            }

            Assertions.assertEquals(OpexError.InvalidOTP, ex.error)
        }

        @Test
        fun `should verify SMS OTP and return next action for EMAIL`() = runBlocking {
            withdrawService = WithdrawService(
                withdrawPersister, walletManager, walletOwnerManager, currencyService,
                transferManager, meterRegistry, gatewayService, precisionService,
                withdrawRequestEventSubmitter, null, otpProxy, profileProxy,
                withdrawOtpPersister, gatewayPersister, SYSTEM_UUID,
                bankAccountValidation = false, actionLimitService = actionLimitService
            )

            val profile = createProfile()
            coEvery { profileProxy.getProfile(TOKEN) } returns profile
            coEvery { otpProxy.verifyOTP(any()) } returns OTPVerifyResponse(true, OTPResultType.VALID, "trace-321")
            coEvery { withdrawOtpPersister.save(any()) } returns Unit

            val result = withdrawService.verifyOTP(TOKEN, USER_UUID, WITHDRAW_UUID, OTPType.SMS, VALID_OTP)

            Assertions.assertEquals(WithdrawStatus.REQUESTED, result.status)
            Assertions.assertEquals(WithdrawNextAction.OTP_EMAIL, result.nextAction)
            coVerifyOrder {
                withdrawPersister.lockByWithdrawUuid(WITHDRAW_UUID)
                withdrawOtpPersister.findByWithdrawUuid(WITHDRAW_UUID)
                withdrawOtpPersister.save(match { it.otpType == OTPType.SMS })
            }
        }

        @Test
        fun `should verify EMAIL OTP and return next action for SMS`() = runBlocking {
            withdrawService = WithdrawService(
                withdrawPersister, walletManager, walletOwnerManager, currencyService,
                transferManager, meterRegistry, gatewayService, precisionService,
                withdrawRequestEventSubmitter, null, otpProxy, profileProxy,
                withdrawOtpPersister, gatewayPersister, SYSTEM_UUID,
                bankAccountValidation = false, actionLimitService = actionLimitService
            )

            val profile = createProfile()
            coEvery { profileProxy.getProfile(TOKEN) } returns profile
            coEvery { otpProxy.verifyOTP(any()) } returns OTPVerifyResponse(true, OTPResultType.VALID, "trace-456")
            coEvery { withdrawOtpPersister.save(any()) } returns Unit

            val result = withdrawService.verifyOTP(TOKEN, USER_UUID, WITHDRAW_UUID, OTPType.EMAIL, VALID_OTP)

            Assertions.assertEquals(WithdrawStatus.REQUESTED, result.status)
            Assertions.assertEquals(WithdrawNextAction.OTP_MOBILE, result.nextAction)
            coVerify { withdrawOtpPersister.save(match { it.otpType == OTPType.EMAIL }) }
        }

        @Test
        fun `should create withdraw when all OTPs verified`() = runBlocking {
            verifyFinalCode(createWithdraw(), listOf(WithdrawOtp(WITHDRAW_UUID, "prev", OTPType.EMAIL)))
            coVerify {
                actionLimitService.consumeActionLimit(match { it.amount == WITHDRAW_AMOUNT + WITHDRAW_FEE }, WITHDRAW_UUID)
            }
        }

        @Test
        fun `legacy withdrawal can finish with one required method`() = runBlocking {
            coEvery { profileProxy.withdrawMethods(TOKEN) } returns setOf(OTPType.SMS)
            verifyFinalCode(createWithdraw().copy(otpRequired = 1), emptyList())
        }

        @Test
        fun `withdrawal can finish after a previous TOTP confirmation`() = runBlocking {
            coEvery { profileProxy.withdrawMethods(TOKEN) } returns setOf(OTPType.SMS, OTPType.TOTP)
            verifyFinalCode(createWithdraw(), listOf(WithdrawOtp(WITHDRAW_UUID, "prev", OTPType.TOTP)))
        }

        private suspend fun verifyFinalCode(withdraw: Withdraw, verified: List<WithdrawOtp>) {
            withdrawService = WithdrawService(
                withdrawPersister, walletManager, walletOwnerManager, currencyService,
                transferManager, meterRegistry, gatewayService, precisionService,
                withdrawRequestEventSubmitter, null, otpProxy, profileProxy,
                withdrawOtpPersister, gatewayPersister, SYSTEM_UUID,
                bankAccountValidation = false, actionLimitService = actionLimitService
            )

            val profile = createProfile()
            val owner = createOwner()
            val currency = createCurrency()

            coEvery { profileProxy.getProfile(TOKEN) } returns profile
            coEvery { otpProxy.verifyOTP(any()) } returns OTPVerifyResponse(true, OTPResultType.VALID, "trace-789")
            coEvery { withdrawOtpPersister.save(any()) } returns Unit
            coEvery { withdrawOtpPersister.findByWithdrawUuid(WITHDRAW_UUID) } returns verified
            coEvery { withdrawPersister.findByWithdrawUuid(WITHDRAW_UUID) } returns withdraw
            coEvery { withdrawPersister.lockByWithdrawUuid(WITHDRAW_UUID) } returns withdraw
            coEvery { currencyService.fetchCurrency(any()) } returns currency
            coEvery { walletOwnerManager.findWalletOwner(USER_UUID) } returns owner
            coEvery { walletManager.findWalletByOwnerAndCurrencyAndType(any(), any(), any()) } returns createWallet(
                owner,
                WalletType.MAIN
            )
            coEvery { transferManager.transfer(any()) } returns TransferResultDetailed(mockk(relaxed = true), "tx-test")
            coEvery { withdrawPersister.persist(any()) } returns withdraw

            val result = withdrawService.verifyOTP(TOKEN, USER_UUID, WITHDRAW_UUID, OTPType.SMS, VALID_OTP)

            Assertions.assertEquals(WithdrawStatus.CREATED, result.status)
            Assertions.assertEquals(WithdrawNextAction.WAITING_FOR_ADMIN, result.nextAction)
        }
    }

    @Nested
    inner class AcceptWithdrawTests {

        @Test
        fun `should throw WithdrawNotFound when withdraw does not exist`() = runBlocking {
            coEvery { withdrawPersister.findByWithdrawUuid(WITHDRAW_UUID) } returns null

            val ex = Assertions.assertThrows(OpexException::class.java) {
                runBlocking { withdrawService.acceptWithdraw(WITHDRAW_UUID, "applicator") }
            }

            Assertions.assertEquals(OpexError.WithdrawNotFound, ex.error)
        }

        @Test
        fun `should throw WithdrawCannotBeAccepted when status does not allow acceptance`() = runBlocking {
            val withdraw = createWithdraw(WithdrawStatus.REQUESTED)
            coEvery { withdrawPersister.findByWithdrawUuid(WITHDRAW_UUID) } returns withdraw

            val ex = Assertions.assertThrows(OpexException::class.java) {
                runBlocking { withdrawService.acceptWithdraw(WITHDRAW_UUID, "applicator") }
            }

            Assertions.assertEquals(OpexError.WithdrawCannotBeAccepted, ex.error)
        }

        @Test
        fun `should accept withdraw successfully`() = runBlocking {
            val withdraw = createWithdraw(WithdrawStatus.CREATED)
            coEvery { withdrawPersister.findByWithdrawUuid(WITHDRAW_UUID) } returns withdraw
            coEvery { withdrawPersister.persist(any()) } returns withdraw.copy(status = WithdrawStatus.ACCEPTED)

            val result = withdrawService.acceptWithdraw(WITHDRAW_UUID, "applicator")

            Assertions.assertEquals(WITHDRAW_UUID, result.withdrawId)
            Assertions.assertEquals(WithdrawStatus.ACCEPTED, result.status)
            coVerify { withdrawPersister.persist(match { it.status == WithdrawStatus.ACCEPTED }) }
        }
    }

    @Nested
    inner class CancelWithdrawTests {

        @Test
        fun `should throw WithdrawNotFound when withdraw does not exist`() = runBlocking {
            coEvery { withdrawPersister.findByWithdrawUuid(WITHDRAW_UUID) } returns null

            val ex = Assertions.assertThrows(OpexException::class.java) {
                runBlocking { withdrawService.cancelWithdraw(USER_UUID, WITHDRAW_UUID) }
            }

            Assertions.assertEquals(OpexError.WithdrawNotFound, ex.error)
        }

        @Test
        fun `should throw Forbidden when user does not own withdraw`() = runBlocking {
            val withdraw = createWithdraw().copy(ownerUuid = "different-user")
            coEvery { withdrawPersister.findByWithdrawUuid(WITHDRAW_UUID) } returns withdraw

            val ex = Assertions.assertThrows(OpexException::class.java) {
                runBlocking { withdrawService.cancelWithdraw(USER_UUID, WITHDRAW_UUID) }
            }

            Assertions.assertEquals(OpexError.Forbidden, ex.error)
        }

        @Test
        fun `should throw WithdrawCannotBeCanceled when status does not allow cancellation`() = runBlocking {
            val withdraw = createWithdraw(WithdrawStatus.ACCEPTED)
            coEvery { withdrawPersister.findByWithdrawUuid(WITHDRAW_UUID) } returns withdraw

            val ex = Assertions.assertThrows(OpexException::class.java) {
                runBlocking { withdrawService.cancelWithdraw(USER_UUID, WITHDRAW_UUID) }
            }

            Assertions.assertEquals(OpexError.WithdrawCannotBeCanceled, ex.error)
        }

        @Test
        fun `should cancel withdraw successfully`() = runBlocking {
            val withdraw = createWithdraw(WithdrawStatus.CREATED)
            val owner = createOwner()
            val currency = createCurrency()
            val sourceWallet = createWallet(owner, WalletType.CASHOUT)
            val receiverWallet = createWallet(owner, WalletType.MAIN)

            coEvery { withdrawPersister.findByWithdrawUuid(WITHDRAW_UUID) } returns withdraw
            coEvery { currencyService.fetchCurrency(any()) } returns currency
            coEvery { walletOwnerManager.findWalletOwner(USER_UUID) } returns owner
            coEvery {
                walletManager.findWalletByOwnerAndCurrencyAndType(
                    owner,
                    WalletType.CASHOUT,
                    currency
                )
            } returns sourceWallet
            coEvery {
                walletManager.findWalletByOwnerAndCurrencyAndType(
                    owner,
                    WalletType.MAIN,
                    currency
                )
            } returns receiverWallet
            coEvery { withdrawPersister.persist(any()) } returns withdraw.copy(status = WithdrawStatus.CANCELED)
            coEvery { transferManager.transfer(any()) } returns TransferResultDetailed(mockk(relaxed = true), "tx-test")

            withdrawService.cancelWithdraw(USER_UUID, WITHDRAW_UUID)
            coVerify(exactly = 1) { actionLimitService.releaseWithdrawalLimitUsage(WITHDRAW_UUID) }

            coVerify { withdrawPersister.persist(match { it.status == WithdrawStatus.CANCELED }) }
            coVerify { transferManager.transfer(match { it.transferCategory == TransferCategory.WITHDRAW_CANCEL }) }
        }
    }

    @Nested
    inner class RejectWithdrawTests {

        @Test
        fun `should throw WithdrawNotFound when withdraw does not exist`() = runBlocking {
            val command = WithdrawRejectCommand(WITHDRAW_UUID, "Invalid address", null, "applicator")
            coEvery { withdrawPersister.findByWithdrawUuid(WITHDRAW_UUID) } returns null

            val ex = Assertions.assertThrows(OpexException::class.java) {
                runBlocking { withdrawService.rejectWithdraw(command) }
            }

            Assertions.assertEquals(OpexError.WithdrawNotFound, ex.error)
        }

        @Test
        fun `should throw WithdrawCannotBeRejected when status does not allow rejection`() = runBlocking {
            val command = WithdrawRejectCommand(WITHDRAW_UUID, "Invalid address", null, "applicator")
            val withdraw = createWithdraw(WithdrawStatus.DONE)
            val owner = createOwner()
            val sourceWallet = createWallet(owner, WalletType.CASHOUT)
            val receiverWallet = createWallet(owner, WalletType.MAIN)

            coEvery { withdrawPersister.findByWithdrawUuid(WITHDRAW_UUID) } returns withdraw
            coEvery { walletManager.findWalletById(WALLET_ID) } returns sourceWallet
            coEvery {
                walletManager.findWalletByOwnerAndCurrencyAndType(
                    owner,
                    WalletType.MAIN,
                    any()
                )
            } returns receiverWallet
            coEvery { transferManager.transfer(any()) } returns TransferResultDetailed(mockk(relaxed = true), "tx-test")
            coEvery { withdrawPersister.persist(any()) } returns withdraw.copy(status = WithdrawStatus.REJECTED)

            val ex = Assertions.assertThrows(OpexException::class.java) {
                runBlocking { withdrawService.rejectWithdraw(command) }
            }

            Assertions.assertEquals(OpexError.WithdrawCannotBeRejected, ex.error)
        }

        @Test
        fun `should reject withdraw successfully`() = runBlocking {
            val command = WithdrawRejectCommand(WITHDRAW_UUID, "Invalid address", null, "applicator")
            val withdraw = createWithdraw(WithdrawStatus.ACCEPTED).copy(applicator = "accepting-admin")
            val owner = createOwner()
            val sourceWallet = createWallet(owner, WalletType.CASHOUT)
            val receiverWallet = createWallet(owner, WalletType.MAIN)

            coEvery { withdrawPersister.findByWithdrawUuid(WITHDRAW_UUID) } returns withdraw
            coEvery { walletManager.findWalletById(WALLET_ID) } returns sourceWallet
            coEvery {
                walletManager.findWalletByOwnerAndCurrencyAndType(
                    owner,
                    WalletType.MAIN,
                    any()
                )
            } returns receiverWallet
            coEvery { transferManager.transfer(any()) } returns TransferResultDetailed(mockk(relaxed = true), "tx-test")
            coEvery { withdrawPersister.persist(any()) } returns withdraw.copy(status = WithdrawStatus.REJECTED)

            val result = withdrawService.rejectWithdraw(command)
            coVerify(exactly = 1) { actionLimitService.releaseWithdrawalLimitUsage(WITHDRAW_UUID) }

            Assertions.assertEquals(WITHDRAW_UUID, result.withdrawId)
            Assertions.assertEquals(WithdrawStatus.REJECTED, result.status)
            coVerify {
                withdrawPersister.persist(match {
                    it.status == WithdrawStatus.REJECTED && it.statusReason == "Invalid address" &&
                            it.applicator == command.applicator
                })
            }
        }

        @Test
        fun `should create main wallet if not exists when rejecting withdraw`() = runBlocking {
            val command = WithdrawRejectCommand(WITHDRAW_UUID, "Insufficient funds", null, "applicator")
            val withdraw = createWithdraw(WithdrawStatus.CREATED)
            val owner = createOwner()
            val sourceWallet = createWallet(owner, WalletType.CASHOUT)
            val newWallet = createWallet(owner, WalletType.MAIN)

            coEvery { withdrawPersister.findByWithdrawUuid(WITHDRAW_UUID) } returns withdraw
            coEvery { walletManager.findWalletById(WALLET_ID) } returns sourceWallet
            coEvery { walletManager.findWalletByOwnerAndCurrencyAndType(owner, WalletType.MAIN, any()) } returns null
            coEvery { walletManager.createWallet(any(), any(), any(), any()) } returns newWallet
            coEvery { transferManager.transfer(any()) } returns TransferResultDetailed(mockk(relaxed = true), "tx-test")
            coEvery { withdrawPersister.persist(any()) } returns withdraw.copy(status = WithdrawStatus.REJECTED)

            withdrawService.rejectWithdraw(command)

            coVerify { walletManager.createWallet(owner, any(), any(), WalletType.MAIN) }
            coVerify { withdrawPersister.persist(match { it.applicator == command.applicator }) }
        }

        @Test
        fun `should throw InvalidWithdrawAddress when address does not match network regex`() = runBlocking {
            val command = createWithdrawCommand().apply { destAddress = "invalid_address" }
            val owner = createOwner()
            val currency = createCurrency()

            coEvery { precisionService.validatePrecision(any(), any()) } returns Unit
            coEvery { currencyService.fetchCurrency(any()) } returns currency
            coEvery { walletOwnerManager.findWalletOwner(USER_UUID) } returns owner
            coEvery {
                walletManager.findWalletByOwnerAndCurrencyAndType(
                    owner,
                    WalletType.MAIN,
                    currency
                )
            } returns createWallet(owner, WalletType.MAIN)
            coEvery {
                walletManager.findWalletByOwnerAndCurrencyAndType(
                    owner,
                    WalletType.CASHOUT,
                    currency
                )
            } returns createWallet(owner, WalletType.CASHOUT)
            coEvery { gatewayService.fetchGateway(any(), any()) } returns OnChainGatewayCommand(
                currencySymbol = CURRENCY,
                implementationSymbol = DEST_SYMBOL,
                chain = DEST_NETWORK,
                decimal = DECIMAL,
                isWithdrawActive = true,
                withdrawAllowed = true,
                withdrawFee = WITHDRAW_FEE,
                withdrawMin = MIN_AMOUNT,
                withdrawMax = MAX_AMOUNT
            )
            coEvery { gatewayPersister.getAddressRegex(DEST_NETWORK) } returns "^0x[a-fA-F0-9]{40}$"

            val ex = Assertions.assertThrows(OpexException::class.java) {
                runBlocking { withdrawService.requestWithdraw(command, TOKEN) }
            }

            Assertions.assertEquals(OpexError.InvalidWithdrawAddress, ex.error)
        }

        @Test
        fun `should pass validation when address matches network regex`() = runBlocking {
            val validAddress = "0x1234567890123456789012345678901234567890"
            val command = createWithdrawCommand().apply { destAddress = validAddress }
            val owner = createOwner()
            val currency = createCurrency()
            val withdraw = createWithdraw().copy(destAddress = validAddress)

            coEvery { precisionService.validatePrecision(any(), any()) } returns Unit
            coEvery { currencyService.fetchCurrency(any()) } returns currency
            coEvery { walletOwnerManager.findWalletOwner(USER_UUID) } returns owner
            coEvery {
                walletManager.findWalletByOwnerAndCurrencyAndType(
                    owner,
                    WalletType.MAIN,
                    currency
                )
            } returns createWallet(owner, WalletType.MAIN)
            coEvery {
                walletManager.findWalletByOwnerAndCurrencyAndType(
                    owner,
                    WalletType.CASHOUT,
                    currency
                )
            } returns createWallet(owner, WalletType.CASHOUT)
            coEvery { gatewayService.fetchGateway(any(), any()) } returns OnChainGatewayCommand(
                currencySymbol = CURRENCY,
                implementationSymbol = DEST_SYMBOL,
                chain = DEST_NETWORK,
                decimal = DECIMAL,
                isWithdrawActive = true,
                withdrawAllowed = true,
                withdrawFee = WITHDRAW_FEE,
                withdrawMin = MIN_AMOUNT,
                withdrawMax = MAX_AMOUNT
            )
            coEvery { gatewayPersister.getAddressRegex(DEST_NETWORK) } returns "^0x[a-fA-F0-9]{40}$"
            coEvery { withdrawPersister.persist(any()) } returns withdraw
            coEvery { withdrawPersister.findByWithdrawUuid(any()) } returns withdraw
            coEvery { transferManager.transfer(any()) } returns TransferResultDetailed(mockk(relaxed = true), "tx-test")

            val result = withdrawService.requestWithdraw(command, TOKEN)

            Assertions.assertNotNull(result)
            Assertions.assertEquals(WITHDRAW_UUID, result.withdrawId)
        }
    }

    @Nested
    inner class DoneWithdrawTests {

        @Test
        fun `should throw WithdrawNotFound when withdraw does not exist`() = runBlocking {
            val command = WithdrawDoneCommand(WITHDRAW_UUID, BigDecimal.ONE, "tx-ref-123", "test", "test", "test")
            coEvery { withdrawPersister.findByWithdrawUuid(WITHDRAW_UUID) } returns null

            val ex = Assertions.assertThrows(OpexException::class.java) {
                runBlocking { withdrawService.doneWithdraw(command) }
            }

            Assertions.assertEquals(OpexError.WithdrawNotFound, ex.error)
            coVerify(exactly = 0) { transferManager.transfer(any()) }
        }

        @Test
        fun `should throw WithdrawCannotBeDone when status does not allow completion`() = runBlocking {
            val command = WithdrawDoneCommand(WITHDRAW_UUID, BigDecimal.ONE, "tx-ref-123", "test", "test", "test")
            val withdraw = createWithdraw(WithdrawStatus.REQUESTED)
            coEvery { withdrawPersister.findByWithdrawUuid(WITHDRAW_UUID) } returns withdraw

            val ex = Assertions.assertThrows(OpexException::class.java) {
                runBlocking { withdrawService.doneWithdraw(command) }
            }

            Assertions.assertEquals(OpexError.WithdrawCannotBeDone, ex.error)
            coVerify(exactly = 0) { transferManager.transfer(any()) }
        }

        @Test
        fun `should mark withdraw as done successfully`() = runBlocking {
            val command = WithdrawDoneCommand(WITHDRAW_UUID, BigDecimal.ONE, "tx-ref-123", "test", "test", "test")
            val withdraw = createWithdraw(WithdrawStatus.ACCEPTED).copy(applicator = "accepting-admin")
            val systemOwner = createSystemOwner()
            val sourceWallet = createWallet(createOwner(), WalletType.CASHOUT)
            val receiverWallet = createWallet(systemOwner, WalletType.MAIN)

            coEvery { withdrawPersister.findByWithdrawUuid(WITHDRAW_UUID) } returns withdraw
            coEvery { walletOwnerManager.findWalletOwner(SYSTEM_UUID) } returns systemOwner
            coEvery { walletManager.findWalletById(WALLET_ID) } returns sourceWallet
            coEvery {
                walletManager.findWalletByOwnerAndCurrencyAndType(any(), any(), any())
            } returns receiverWallet
            coEvery { transferManager.transfer(any()) } returns TransferResultDetailed(mockk(relaxed = true), "tx-test")
            coEvery { withdrawPersister.persist(any()) } returns withdraw.copy(status = WithdrawStatus.DONE)

            val result = withdrawService.doneWithdraw(command)
            coVerify(exactly = 0) { actionLimitService.releaseWithdrawalLimitUsage(WITHDRAW_UUID) }

            Assertions.assertEquals(WITHDRAW_UUID, result.withdrawId)
            Assertions.assertEquals(WithdrawStatus.DONE, result.status)
            coVerify { transferManager.transfer(any()) }
            coVerify {
                withdrawPersister.persist(match {
                    it.status == WithdrawStatus.DONE && it.applicator == command.applicator
                })
            }
        }

        @Test
        fun `should create system wallet if not exists when doing withdraw`() = runBlocking {
            val command = WithdrawDoneCommand(WITHDRAW_UUID, BigDecimal.ONE, "tx-ref-123", "test", "test", "test")
            val withdraw = createWithdraw(WithdrawStatus.ACCEPTED)
            val systemOwner = createSystemOwner()
            val sourceWallet = createWallet(createOwner(), WalletType.CASHOUT)
            val newWallet = createWallet(systemOwner, WalletType.MAIN)

            coEvery { withdrawPersister.findByWithdrawUuid(WITHDRAW_UUID) } returns withdraw
            coEvery { walletOwnerManager.findWalletOwner(SYSTEM_UUID) } returns systemOwner
            coEvery { walletManager.findWalletById(WALLET_ID) } returns sourceWallet
            coEvery { walletManager.findWalletByOwnerAndCurrencyAndType(any(), any(), any()) } returns null
            coEvery { walletManager.createWallet(any(), any(), any(), any()) } returns newWallet
            coEvery { transferManager.transfer(any()) } returns TransferResultDetailed(mockk(relaxed = true), "tx-test")
            coEvery { withdrawPersister.persist(any()) } returns withdraw.copy(status = WithdrawStatus.DONE)

            withdrawService.doneWithdraw(command)

            coVerify {
                walletManager.createWallet(
                    systemOwner,
                    any(),
                    match { it.symbol == sourceWallet.currency.symbol },
                    WalletType.MAIN
                )
            }
        }
    }


    @Nested
    inner class FindWithdrawTests {

        @Test
        fun `should return null when withdraw not found`() = runBlocking {
            coEvery { withdrawPersister.findWithdrawResponseById(WITHDRAW_UUID) } returns null

            val result = withdrawService.findWithdraw(WITHDRAW_UUID)

            Assertions.assertNull(result)
        }

        @Test
        fun `should return withdraw response when found`() = runBlocking {
            val withdrawResponse = mockk<WithdrawResponse>()
            coEvery { withdrawPersister.findWithdrawResponseById(WITHDRAW_UUID) } returns withdrawResponse

            val result = withdrawService.findWithdraw(WITHDRAW_UUID)

            Assertions.assertEquals(withdrawResponse, result)
        }
    }

    @Nested
    inner class FindByCriteriaTests {

        @Test
        fun `should find withdraws by criteria`() = runBlocking {
            val withdrawList = listOf(mockk<WithdrawAdminResponse>(), mockk())
            val statuses = listOf(WithdrawStatus.CREATED, WithdrawStatus.ACCEPTED)

            coEvery {
                withdrawPersister.findByCriteria(
                    USER_UUID, null, CURRENCY, null, null, statuses, null, null, true, 0, 10
                )
            } returns withdrawList

            val result = withdrawService.findByCriteria(
                USER_UUID, null, CURRENCY, null, null, statuses, null, null, true, 0, 10
            )

            Assertions.assertEquals(2, result.size)
            coVerify {
                withdrawPersister.findByCriteria(
                    USER_UUID,
                    null,
                    CURRENCY,
                    null,
                    null,
                    statuses,
                    null,
                    null,
                    true,
                    0,
                    10
                )
            }
        }

        @Test
        fun `should find withdraws with all criteria parameters`() = runBlocking {
            val withdrawList = listOf(mockk<WithdrawAdminResponse>())
            val startTime = LocalDateTime.now().minusDays(7)
            val endTime = LocalDateTime.now()
            val statuses = listOf(WithdrawStatus.DONE)

            coEvery {
                withdrawPersister.findByCriteria(
                    USER_UUID, null, CURRENCY, "tx-ref", DEST_ADDRESS, statuses, startTime, endTime, false, 10, 20
                )
            } returns withdrawList

            val result = withdrawService.findByCriteria(
                USER_UUID, null, CURRENCY, "tx-ref", DEST_ADDRESS, statuses, startTime, endTime, false, 10, 20
            )

            Assertions.assertEquals(1, result.size)
        }
    }

    @Nested
    inner class FindWithdrawHistoryTests {

        @Test
        fun `should find withdraw history for user`() = runBlocking {
            val withdrawList = listOf(mockk<WithdrawResponse>(), mockk(), mockk())

            coEvery {
                withdrawPersister.findWithdrawHistory(USER_UUID, CURRENCY, null, null, 10, 0, false, null)
            } returns withdrawList

            val result = withdrawService.findWithdrawHistory(USER_UUID, CURRENCY, null, null, 10, 0, false, null)

            Assertions.assertEquals(3, result.size)
            coVerify { withdrawPersister.findWithdrawHistory(USER_UUID, CURRENCY, null, null, 10, 0, false, null) }
        }

        @Test
        fun `should find withdraw history with time range`() = runBlocking {
            val startTime = LocalDateTime.now().minusMonths(1)
            val endTime = LocalDateTime.now()
            val withdrawList = listOf(mockk<WithdrawResponse>())

            coEvery {
                withdrawPersister.findWithdrawHistory(USER_UUID, null, startTime, endTime, 50, 5, true, null)
            } returns withdrawList

            val result = withdrawService.findWithdrawHistory(USER_UUID, null, startTime, endTime, 50, 5, true, null)

            Assertions.assertEquals(1, result.size)
        }
    }

    @Nested
    inner class FindWithdrawHistoryCountTests {

        @Test
        fun `should return withdraw history count`() = runBlocking {
            coEvery {
                withdrawPersister.findWithdrawHistoryCount(USER_UUID, CURRENCY, null, null, null)
            } returns 42L

            val result = withdrawService.findWithdrawHistoryCount(USER_UUID, CURRENCY, null, null, null)

            Assertions.assertEquals(42L, result)
        }

        @Test
        fun `should return withdraw history count with time range`() = runBlocking {
            val startTime = LocalDateTime.now().minusDays(30)
            val endTime = LocalDateTime.now()

            coEvery {
                withdrawPersister.findWithdrawHistoryCount(USER_UUID, null, startTime, endTime, null)
            } returns 15L

            val result = withdrawService.findWithdrawHistoryCount(USER_UUID, null, startTime, endTime, null)

            Assertions.assertEquals(15L, result)
        }
    }

    @Nested
    inner class GetWithdrawSummaryTests {

        @Test
        fun `should return withdraw summary`() = runBlocking {
            val summaryList = listOf(
                TransactionSummary(CURRENCY, BigDecimal.TEN),
                TransactionSummary("ETH", BigDecimal.ONE)
            )

            coEvery {
                withdrawPersister.getWithdrawSummary(USER_UUID, null, null, null)
            } returns summaryList

            val result = withdrawService.getWithdrawSummary(USER_UUID, null, null, null)

            Assertions.assertEquals(2, result.size)
            Assertions.assertEquals(CURRENCY, result[0].currency)
            Assertions.assertEquals(BigDecimal.TEN, result[0].amount)
        }

        @Test
        fun `should return withdraw summary with parameters`() = runBlocking {
            val startTime = LocalDateTime.now().minusMonths(3)
            val endTime = LocalDateTime.now()
            val summaryList = listOf(TransactionSummary(CURRENCY, BigDecimal.ONE))

            coEvery {
                withdrawPersister.getWithdrawSummary(USER_UUID, startTime, endTime, 10)
            } returns summaryList

            val result = withdrawService.getWithdrawSummary(USER_UUID, startTime, endTime, 10)

            Assertions.assertEquals(1, result.size)
        }
    }

    @Nested
    inner class ImpersonateWithdrawTests {

        private val adminUuid = "admin-uuid"
        private val persisted = mutableListOf<Withdraw>()
        private val transfer = slot<TransferCommand>()

        private fun command(amount: String = "1.0", fee: String = "0.05") = ImpersonateWithdrawCommand(
            USER_UUID, CURRENCY, BigDecimal(amount), BigDecimal(fee), DEST_ADDRESS, null, "gateway-uuid", adminUuid
        )

        // every limit is on and would reject a user: OTP, level limit, bank account validation
        private fun prepare(balance: BigDecimal = BigDecimal("100"), gatewayActive: Boolean = true) {
            withdrawService = WithdrawService(
                withdrawPersister,
                walletManager,
                walletOwnerManager,
                currencyService,
                transferManager,
                meterRegistry,
                gatewayService,
                precisionService,
                withdrawRequestEventSubmitter,
                accountingTransactionEventSubmitter,
                otpProxy,
                profileProxy,
                withdrawOtpPersister,
                gatewayPersister,
                SYSTEM_UUID,
                bankAccountValidation = true, actionLimitService = actionLimitService
            )
            val owner = createOwner().copy(level = "1")
            val currency = createCurrency()
            coEvery { precisionService.validatePrecision(any(), any()) } returns Unit
            coEvery { currencyService.fetchCurrency(any()) } returns currency
            coEvery { walletOwnerManager.findWalletOwner(USER_UUID) } returns owner
            coEvery {
                walletManager.findWalletByOwnerAndCurrencyAndType(owner, WalletType.MAIN, currency)
            } returns createWallet(owner, WalletType.MAIN, balance)
            coEvery {
                walletManager.findWalletByOwnerAndCurrencyAndType(owner, WalletType.CASHOUT, currency)
            } returns createWallet(owner, WalletType.CASHOUT)
            coEvery { gatewayService.fetchGateway(any(), any()) } returns OnChainGatewayCommand(
                currencySymbol = CURRENCY,
                implementationSymbol = DEST_SYMBOL,
                chain = DEST_NETWORK,
                decimal = DECIMAL,
                isWithdrawActive = gatewayActive,
                withdrawAllowed = true,
                withdrawFee = WITHDRAW_FEE,
                withdrawMin = MIN_AMOUNT,
                withdrawMax = MAX_AMOUNT
            )
            coEvery { gatewayPersister.getAddressRegex(DEST_NETWORK) } returns ".*"
            coEvery { withdrawPersister.persist(any()) } answers {
                firstArg<Withdraw>().copy(withdrawId = 1L).also { persisted.add(it) }
            }
            coEvery { withdrawPersister.findByWithdrawUuid(any()) } answers { persisted.last().copy() }
            coEvery { transferManager.transfer(capture(transfer)) } returns TransferResultDetailed(mockk(relaxed = true), "tx-test")
            coEvery {
                withdrawRequestEventSubmitter.send(
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any(),
                    any()
                )
            } returns Unit
        }

        private fun assertFails(error: OpexError, command: ImpersonateWithdrawCommand) {
            val ex = Assertions.assertThrows(OpexException::class.java) {
                runBlocking { withdrawService.impersonateWithdraw(command) }
            }
            Assertions.assertEquals(error, ex.error)
            coVerify(exactly = 0) { transferManager.transfer(any()) }
        }

        @Test
        fun `should create withdraw with admin fee and without otp`(): Unit = runBlocking {
            prepare()

            val request = command()
            val result = withdrawService.impersonateWithdraw(request)

            coVerify(exactly = 1) {
                actionLimitService.consumeActionLimit(match {
                    it.actorUuid == adminUuid && it.action == LimitAction.ADMIN_IMPERSONATED_WITHDRAW &&
                        it.amount.compareTo(request.amount) == 0
                }, any())
            }
            coVerify(exactly = 0) {
                actionLimitService.consumeActionLimit(match { it.action == LimitAction.WITHDRAW }, any())
            }

            Assertions.assertEquals(WithdrawStatus.CREATED, result.status)
            Assertions.assertEquals(WithdrawNextAction.WAITING_FOR_ADMIN, result.nextAction)
            with(persisted.last()) {
                Assertions.assertEquals(WithdrawStatus.CREATED, status)
                Assertions.assertEquals(USER_UUID, ownerUuid)
                Assertions.assertEquals(adminUuid, applicator)
                Assertions.assertEquals(BigDecimal("0.05"), appliedFee)
                Assertions.assertEquals(0, BigDecimal("0.95").compareTo(amount))
                Assertions.assertEquals(0, otpRequired)
                Assertions.assertTrue(impersonated)
                Assertions.assertEquals(command().gatewayUuid, gatewayUuid)
                Assertions.assertEquals("tx-test", requestTransaction)
            }
            with(transfer.captured) {
                Assertions.assertEquals(TransferCategory.IMPERSONATED_WITHDRAW, transferCategory)
                Assertions.assertEquals(WalletType.MAIN, sourceWallet.type)
                Assertions.assertEquals(WalletType.CASHOUT, destWallet.type)
                Assertions.assertEquals(0, BigDecimal.ONE.compareTo(amount.amount))
            }
            coVerify(exactly = 0) { otpProxy.requestOTP(any()) }
        }

        @Test
        fun `should use impersonated category for done, reject and cancel`(): Unit = runBlocking {
            prepare()
            val system = createSystemOwner()
            val userWallet = createWallet(createOwner(), WalletType.CASHOUT)
            coEvery { walletOwnerManager.findWalletOwner(SYSTEM_UUID) } returns system
            coEvery { walletManager.findWalletById(any()) } returns userWallet
            coEvery { walletManager.findWalletByOwnerAndCurrencyAndType(any(), any(), any()) } returns userWallet

            fun given(status: WithdrawStatus) =
                persisted.add(createWithdraw(status).copy(impersonated = true, otpRequired = 0))

            suspend fun assertImpersonated(status: WithdrawStatus, action: suspend () -> Unit) {
                given(status)
                action()
                Assertions.assertEquals(TransferCategory.IMPERSONATED_WITHDRAW, transfer.captured.transferCategory)
                Assertions.assertTrue(persisted.last().impersonated)
                Assertions.assertEquals(0, persisted.last().otpRequired)
            }

            assertImpersonated(WithdrawStatus.ACCEPTED) {
                withdrawService.doneWithdraw(WithdrawDoneCommand(WITHDRAW_UUID, null, "ref", null, null, adminUuid))
            }
            assertImpersonated(WithdrawStatus.CREATED) {
                withdrawService.rejectWithdraw(WithdrawRejectCommand(WITHDRAW_UUID, "reason", null, adminUuid))
            }
            assertImpersonated(WithdrawStatus.CREATED) {
                withdrawService.cancelWithdraw(USER_UUID, WITHDRAW_UUID)
            }
        }

        @Test
        fun `should ignore level limit and gateway min and max`(): Unit = runBlocking {
            prepare()

            withdrawService.impersonateWithdraw(command(amount = "50", fee = "0"))
            withdrawService.impersonateWithdraw(command(amount = "0.001", fee = "0"))

            coVerify(exactly = 2) { transferManager.transfer(any()) }
            coVerify(exactly = 0) { actionLimitService.validateActionLimit(any()) }
        }

        @Test
        fun `should reject invalid amount or fee`() {
            prepare()
            assertFails(OpexError.InvalidAmount, command(amount = "0", fee = "0"))
            assertFails(OpexError.InvalidAmount, command(fee = "-0.1"))
            assertFails(OpexError.InvalidAmount, command(amount = "1", fee = "1"))
        }

        @Test
        fun `should still require enough balance`() {
            prepare(balance = BigDecimal("0.99"))
            assertFails(OpexError.WithdrawAmountExceedsWalletBalance, command())
        }

        @Test
        fun `should still require an active gateway`() {
            prepare(gatewayActive = false)
            assertFails(OpexError.WithdrawNotAllowed, command())
        }
    }

    @Nested
    inner class WithdrawLimitTests {

        @Test
        fun `should check withdraw limit when enabled`() = runBlocking {
            withdrawService = WithdrawService(
                withdrawPersister, walletManager, walletOwnerManager, currencyService,
                transferManager, meterRegistry, gatewayService, precisionService,
                withdrawRequestEventSubmitter, null, otpProxy, profileProxy,
                withdrawOtpPersister, gatewayPersister, SYSTEM_UUID,
                bankAccountValidation = false, actionLimitService = actionLimitService
            )

            val command = createWithdrawCommand()
            val currency = createCurrency()

            coEvery { precisionService.validatePrecision(any(), any()) } returns Unit
            coEvery {
                walletOwnerManager.findWalletOwner(USER_UUID)
            } returns createOwner()
            coEvery { gatewayService.fetchGateway(any(), any()) } returns OnChainGatewayCommand(
                currencySymbol = CURRENCY,
                implementationSymbol = DEST_SYMBOL,
                chain = DEST_NETWORK,
                decimal = DECIMAL,
                isWithdrawActive = true,
                withdrawAllowed = true,
                withdrawFee = WITHDRAW_FEE,
                withdrawMin = MIN_AMOUNT,
                withdrawMax = MAX_AMOUNT
            )
            coEvery { currencyService.fetchCurrency(any()) } returns currency
            coEvery { actionLimitService.validateActionLimit(any()) } throws OpexError.WithdrawAmountExceeds.exception()
            coEvery {
                gatewayPersister.getAddressRegex(DEST_NETWORK)
            } returns ".*"

            val ex = Assertions.assertThrows(OpexException::class.java) {
                runBlocking { withdrawService.requestWithdraw(command, TOKEN) }
            }

            Assertions.assertEquals(OpexError.WithdrawAmountExceeds, ex.error)
            coVerify { actionLimitService.validateActionLimit(match { it.actorUuid == USER_UUID && it.userLevel == "user-1" }) }
        }

        @Test
        fun `should allow withdraw when limit check passes`() = runBlocking {
            withdrawService = WithdrawService(
                withdrawPersister, walletManager, walletOwnerManager, currencyService,
                transferManager, meterRegistry, gatewayService, precisionService,
                withdrawRequestEventSubmitter, null, otpProxy, profileProxy,
                withdrawOtpPersister, gatewayPersister, SYSTEM_UUID,
                bankAccountValidation = false, actionLimitService = actionLimitService
            )

            val command = createWithdrawCommand()
            val owner = createOwner()
            val currency = createCurrency()
            val withdraw = createWithdraw()

            coEvery { precisionService.validatePrecision(any(), any()) } returns Unit
            coEvery { currencyService.fetchCurrency(any()) } returns currency
            coEvery { walletOwnerManager.findWalletOwner(USER_UUID) } returns owner
            coEvery {
                walletManager.findWalletByOwnerAndCurrencyAndType(
                    owner,
                    WalletType.MAIN,
                    currency
                )
            } returns createWallet(owner, WalletType.MAIN)
            coEvery {
                walletManager.findWalletByOwnerAndCurrencyAndType(
                    owner,
                    WalletType.CASHOUT,
                    currency
                )
            } returns createWallet(owner, WalletType.CASHOUT)
            coEvery { gatewayService.fetchGateway(any(), any()) } returns OnChainGatewayCommand(
                currencySymbol = CURRENCY,
                implementationSymbol = DEST_SYMBOL,
                chain = DEST_NETWORK,
                decimal = DECIMAL,
                isWithdrawActive = true,
                withdrawAllowed = true,
                withdrawFee = WITHDRAW_FEE,
                withdrawMin = MIN_AMOUNT,
                withdrawMax = MAX_AMOUNT
            )
            coEvery { withdrawPersister.persist(any()) } returns withdraw
            coEvery { withdrawPersister.findByWithdrawUuid(any()) } returns withdraw
            coEvery { transferManager.transfer(any()) } returns TransferResultDetailed(mockk(relaxed = true), "tx-test")
            coEvery {
                gatewayPersister.getAddressRegex(DEST_NETWORK)
            } returns ".*"

            val result = withdrawService.requestWithdraw(command, TOKEN)

            Assertions.assertEquals(WITHDRAW_UUID, result.withdrawId)
            coVerify { actionLimitService.validateActionLimit(match { it.actorUuid == USER_UUID && it.userLevel == "user-1" }) }

            val company = owner.copy(level = PersonType.LEGAL.name)
            coEvery { walletOwnerManager.findWalletOwner(USER_UUID) } returns company
            coEvery { walletManager.findWalletByOwnerAndCurrencyAndType(company, any(), currency) } returns
                createWallet(company, WalletType.MAIN)
            Assertions.assertEquals(WITHDRAW_UUID, withdrawService.requestWithdraw(command, TOKEN).withdrawId)
            coVerify(exactly = 2) { actionLimitService.validateActionLimit(any()) }
        }
    }
}
