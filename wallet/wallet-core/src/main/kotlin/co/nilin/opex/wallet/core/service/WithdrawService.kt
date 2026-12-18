package co.nilin.opex.wallet.core.service

import co.nilin.opex.common.OpexError
import co.nilin.opex.common.security.JwtUtils
import co.nilin.opex.common.security.Permissions
import co.nilin.opex.wallet.core.inout.*
import co.nilin.opex.wallet.core.inout.otp.*
import co.nilin.opex.wallet.core.model.*
import co.nilin.opex.wallet.core.model.WithdrawType
import co.nilin.opex.wallet.core.spi.*
import io.micrometer.core.instrument.MeterRegistry
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.math.BigDecimal
import java.time.LocalDateTime
import java.util.*

@Service
class WithdrawService(
    private val withdrawPersister: WithdrawPersister,
    private val walletManager: WalletManager,
    private val walletOwnerManager: WalletOwnerManager,
    private val currencyService: CurrencyServiceManager,
    private val transferManager: TransferManager,
    private val meterRegistry: MeterRegistry,
    private val gatewayService: GatewayService,
    private val precisionService: PrecisionService,
    private val accountantProxy: AccountantProxy,
    private val withdrawRequestEventSubmitter: WithdrawRequestEventSubmitter,
    private val accountingTransactionEventSubmitter: AccountingTransactionEventSubmitter? = null,
    private val otpProxy: OtpProxy,
    private val profileProxy: ProfileProxy,
    private val withdrawOtpPersister: WithdrawOtpPersister,
    @Qualifier("onChainGateway") private val bcGatewayProxy: GatewayPersister,
    @Value("\${app.system.uuid}") private val systemUuid: String,
    @Value("\${app.withdraw.limit.enabled}") private val withdrawLimitEnabled: Boolean,
    @Value("\${app.withdraw.bank-account-validation}") private val bankAccountValidation: Boolean,
    private val internalTransfers: InternalTransferService,
    private val internalDeposit: InternalDeposit,
) {
    private val logger = LoggerFactory.getLogger(WithdrawService::class.java)

    suspend fun findRecipient(token: String, sender: String, username: String): RecipientName {
        val user = internalTransfers.recipient(token, sender, username)
        return RecipientName(user.firstName, user.lastName)
    }

    suspend fun isInternalAddress(token: String, sender: String, request: InternalAddressRequest): Boolean =
        internalTransfers.addressOwner(token, sender, request.address, request.network, request.memo) != null

    @Transactional
    suspend fun requestWithdraw(
        withdrawCommand: WithdrawCommand,
        token: String,
        permissions: Set<String>? = null
    ): WithdrawActionResult {
        precisionService.validatePrecision(withdrawCommand.amount, withdrawCommand.currency)
        val withdrawData: GatewayData =
            fetchWithdrawData(withdrawCommand) ?: throw OpexError.GatewayNotFount.exception()
        permissions?.let {
            ensureWithdrawPermission(withdrawCommand.withdrawType, withdrawCommand.transferMethod, withdrawCommand.currency, it)
        }
        if (!withdrawData.isEnabled)
            throw OpexError.WithdrawNotAllowed.exception()
        if (withdrawCommand.withdrawType != WithdrawType.OFF_CHAIN)
            validateDestAddress(withdrawCommand)
        if (bankAccountValidation)
            verifyOwnershipForWithdraw(token, withdrawCommand)

        val currency = currencyService.fetchCurrency(FetchCurrency(symbol = withdrawCommand.currency))
            ?: throw OpexError.CurrencyNotFound.exception()

        val owner = walletOwnerManager.findWalletOwner(withdrawCommand.uuid)
            ?: throw OpexError.WalletOwnerNotFound.exception()

        if (withdrawLimitEnabled && !owner.isLegal) {
            val userRole =
                UserRole.getHighestRoleKeycloakName(JwtUtils.extractRoles(token)) ?: UserRole.USER_1.keycloakName
            val canWithdraw = accountantProxy.canRequestWithdraw(
                withdrawCommand.uuid,
                userRole,
                withdrawCommand.currency,
                withdrawCommand.amount
            )
            if (!canWithdraw) throw OpexError.WithdrawAmountExceeds.exception()
        }

        val sourceWallet = walletManager.findWalletByOwnerAndCurrencyAndType(owner, WalletType.MAIN, currency)
            ?: throw OpexError.WalletNotFound.exception()

        val receiverWallet = walletManager.findWalletByOwnerAndCurrencyAndType(owner, WalletType.CASHOUT, currency)
            ?: walletManager.createWallet(owner, Amount(currency, BigDecimal.ZERO), currency, WalletType.CASHOUT)

        val receiver = with(withdrawCommand) {
            internalTransfers.resolve(token, uuid, withdrawType, transferMethod, destAddress, destNetwork, destNote)
        }
        if (receiver != null && withdrawCommand.amount <= BigDecimal.ZERO) throw OpexError.InvalidAmount.exception()
        val withdrawFee = if (receiver == null) withdrawData.fee else BigDecimal.ZERO
        val realAmount = withdrawCommand.amount - withdrawFee

        when {
            withdrawCommand.amount > sourceWallet.balance.amount + withdrawFee ->
                throw OpexError.WithdrawAmountExceedsWalletBalance.exception()

            withdrawCommand.amount < withdrawData.minimum ->
                throw OpexError.WithdrawAmountLessThanMinimum.exception()

            !owner.isLegal && withdrawCommand.amount > withdrawData.maximum ->
                throw OpexError.WithdrawAmountGreaterThanMaximum.exception()
        }

        val methods = profileProxy.withdrawMethods(token)
        if (methods.isEmpty()) throw OpexError.OTPRequired.exception("Configure withdrawal OTP methods first")

        val withdraw = withdrawPersister.persist(
            Withdraw(
                withdrawUuid = UUID.randomUUID().toString(),
                ownerUuid = owner.uuid,
                currency = currency.symbol,
                wallet = receiverWallet.id!!,
                amount = realAmount,
                appliedFee = withdrawFee,
                destSymbol = withdrawCommand.destSymbol,
                destAddress = withdrawCommand.destAddress,
                destNetwork = withdrawCommand.destNetwork,
                destNote = withdrawCommand.destNote,
                status = WithdrawStatus.REQUESTED,
                withdrawType = withdrawCommand.withdrawType!!,
                transferMethod = if (receiver == null) withdrawCommand.transferMethod else TransferMethod.INTERNAL,
                otpRequired = methods.size,
                gatewayUuid = withdrawCommand.gatewayUuid
            )
        )

        publishWithdrawEvent(withdraw, WithdrawStatus.REQUESTED)

        return WithdrawActionResult.pending(withdraw.withdrawUuid!!, methods)
    }

    @Transactional
    suspend fun impersonateWithdraw(command: ImpersonateWithdrawCommand): WithdrawActionResult {
        if (command.amount <= BigDecimal.ZERO)
            throw OpexError.InvalidAmount.exception("Amount must be greater than zero")
        if (command.fee < BigDecimal.ZERO || command.fee >= command.amount)
            throw OpexError.InvalidAmount.exception("Fee must be zero or more and less than the amount")
        precisionService.validatePrecision(command.amount, command.currency)
        precisionService.validatePrecision(command.fee, command.currency)

        val withdrawCommand = with(command) {
            WithdrawCommand(
                userUuid, currency, amount, null, destAddress, null, destNote, gatewayUuid, null, null
            )
        }
        val gatewayData = fetchWithdrawData(withdrawCommand) ?: throw OpexError.GatewayNotFount.exception()
        if (!gatewayData.isEnabled)
            throw OpexError.WithdrawNotAllowed.exception()
        if (withdrawCommand.withdrawType != WithdrawType.OFF_CHAIN)
            validateDestAddress(withdrawCommand)

        val currency = currencyService.fetchCurrency(FetchCurrency(symbol = withdrawCommand.currency))
            ?: throw OpexError.CurrencyNotFound.exception()
        val owner = walletOwnerManager.findWalletOwner(command.userUuid)
            ?: throw OpexError.WalletOwnerNotFound.exception()
        val sourceWallet = walletManager.findWalletByOwnerAndCurrencyAndType(owner, WalletType.MAIN, currency)
            ?: throw OpexError.WalletNotFound.exception()
        if (command.amount > sourceWallet.balance.amount)
            throw OpexError.WithdrawAmountExceedsWalletBalance.exception()
        val receiverWallet = walletManager.findWalletByOwnerAndCurrencyAndType(owner, WalletType.CASHOUT, currency)
            ?: walletManager.createWallet(owner, Amount(currency, BigDecimal.ZERO), currency, WalletType.CASHOUT)

        val withdraw = withdrawPersister.persist(
            Withdraw(
                withdrawUuid = UUID.randomUUID().toString(),
                ownerUuid = owner.uuid,
                currency = currency.symbol,
                wallet = receiverWallet.id!!,
                amount = command.amount - command.fee,
                appliedFee = command.fee,
                destSymbol = withdrawCommand.destSymbol,
                destAddress = withdrawCommand.destAddress,
                destNetwork = withdrawCommand.destNetwork,
                destNote = withdrawCommand.destNote,
                status = WithdrawStatus.REQUESTED,
                applicator = command.applicator,
                withdrawType = withdrawCommand.withdrawType!!,
                transferMethod = withdrawCommand.transferMethod,
                otpRequired = 0,
                impersonated = true,
                gatewayUuid = withdrawCommand.gatewayUuid
            )
        )
        createWithdraw(null, withdraw.withdrawUuid!!)
        logger.info(
            "Withdraw {} created by admin {} on behalf of user {}",
            withdraw.withdrawUuid, command.applicator, owner.uuid
        )
        return WithdrawActionResult(
            withdraw.withdrawUuid, WithdrawStatus.CREATED, WithdrawNextAction.WAITING_FOR_ADMIN
        )
    }

    suspend fun requestOTP(
        token: String,
        uuid: String,
        withdrawUuid: String,
        otpType: OTPType,
        permissions: Set<String>? = null
    ): TempOtpResponse {
        val withdraw = withdrawPersister.findByWithdrawUuid(withdrawUuid) ?: throw OpexError.WithdrawNotFound.exception()
        pendingMethods(withdraw, token, uuid, otpType, permissions)
        if (otpType == OTPType.TOTP) {
            val status = otpProxy.totpStatus(uuid)
            if (!status.isEnabled || !status.isActivated) throw OpexError.TOTPSetupIncomplete.exception()
            return TempOtpResponse(otp = null, otpReceiver = status.label?.let { OTPReceiver(it, OTPType.TOTP) })
        }
        val receiver = receiver(token, otpType)
        val request = NewOTPRequest(uuid, listOf(receiver), "${OTPAction.WITHDRAW}:$withdrawUuid")
        return otpProxy.requestOTP(request).apply { otpReceiver = receiver }
    }

    @Transactional
    suspend fun verifyOTP(
        token: String,
        uuid: String,
        withdrawId: String,
        otpType: OTPType,
        otpCode: String,
        permissions: Set<String>? = null
    ): WithdrawActionResult {
        val withdraw = withdrawPersister.lockByWithdrawUuid(withdrawId) ?: throw OpexError.WithdrawNotFound.exception()
        val remaining = pendingMethods(withdraw, token, uuid, otpType, permissions) - otpType
        val trace = if (otpType == OTPType.TOTP) {
            if (!otpProxy.verifyTotp(uuid, otpCode)) throw OpexError.InvalidTOTPCode.exception()
            UUID.randomUUID().toString()
        } else {
            val destination = receiver(token, otpType)
            val result = otpProxy.verifyOTP(
                VerifyOTPRequest(uuid, listOf(OTPCode(otpType, otpCode)), "${OTPAction.WITHDRAW}:$withdrawId", destination.receiver)
            )
            if (!result.result || result.tracingCode == null) throw OpexError.InvalidOTP.exception()
            result.tracingCode
        }
        withdrawOtpPersister.save(WithdrawOtp(withdrawId, trace, otpType))
        if (remaining.isNotEmpty()) return WithdrawActionResult.pending(withdrawId, remaining)

        if (withdraw.transferMethod != TransferMethod.INTERNAL) {
            createWithdraw(token, withdrawId)
            return WithdrawActionResult(withdrawId, WithdrawStatus.CREATED, WithdrawNextAction.WAITING_FOR_ADMIN)
        }

        val receiver = with(withdraw) {
            internalTransfers.resolve(token, ownerUuid, withdrawType, transferMethod, destAddress!!, destNetwork, destNote)
        } ?: throw OpexError.InvalidWithdrawAddress.exception()
        internalTransfers.checkDepositPermission(receiver, withdraw.currency)
        val created = createWithdraw(token, withdrawId)
        val movement = internalDeposit.creditInternal(created, receiver)
        val done = withdrawPersister.persist(created.copy(
            finalizedTransaction = movement.tx,
            destAmount = created.amount,
            destTransactionRef = withdrawBusinessReference(withdrawId, WithdrawStatus.DONE),
            status = WithdrawStatus.DONE,
            lastUpdateDate = LocalDateTime.now()
        ))
        publishWithdrawEvent(created, WithdrawStatus.CREATED)
        publishWithdrawEvent(done, WithdrawStatus.DONE, movement.transferResult)
        return WithdrawActionResult(withdrawId, WithdrawStatus.DONE)
    }

    private suspend fun pendingMethods(
        withdraw: Withdraw, token: String, uuid: String, method: OTPType, permissions: Set<String>?
    ): Set<OTPType> {
        if (withdraw.ownerUuid != uuid) throw OpexError.Forbidden.exception()
        permissions?.let { ensureWithdrawPermission(withdraw.withdrawType, withdraw.transferMethod, withdraw.currency, it) }
        if (withdraw.status != WithdrawStatus.REQUESTED || withdraw.impersonated)
            throw OpexError.OTPCannotBeRequested.exception()
        if (!withdraw.createDate.plusMinutes(10).isAfter(LocalDateTime.now()))
            throw OpexError.WithdrawRequestExpired.exception()
        val methods = profileProxy.withdrawMethods(token)
        if (methods.isEmpty() || method !in methods)
            throw OpexError.InvalidOTPType.exception()

        val verified = withdrawOtpPersister.findByWithdrawUuid(withdraw.withdrawUuid!!).map { it.otpType }
        if (method in verified) throw OpexError.OTPAlreadyRequested.exception()
        return methods - verified.toSet()
    }

    private suspend fun receiver(token: String, type: OTPType): OTPReceiver {
        if (type == OTPType.TOTP) throw OpexError.OTPCannotBeRequested.exception()
        val profile = profileProxy.getProfile(token)
        val address = if (type == OTPType.SMS) profile.mobile else profile.email
        return OTPReceiver(address?.takeIf { it.isNotBlank() } ?: throw OpexError.InvalidOTPType.exception(), type)
    }

    /** @param token token of the withdraw owner, needed for the limit check; null only for an impersonated withdraw */
    private suspend fun createWithdraw(token: String?, withdrawUuid: String): Withdraw {
        val withdraw =
            withdrawPersister.findByWithdrawUuid(withdrawUuid) ?: throw OpexError.WithdrawNotFound.exception()
        val currency = currencyService.fetchCurrency(FetchCurrency(symbol = withdraw.currency))
            ?: throw OpexError.CurrencyNotFound.exception()
        val owner =
            walletOwnerManager.findWalletOwner(withdraw.ownerUuid) ?: throw OpexError.WalletOwnerNotFound.exception()
        if (!withdraw.impersonated) validateUserWithdrawLimit(token!!, owner, withdraw.currency, withdraw.amount)
        val sourceWallet = walletManager.findWalletByOwnerAndCurrencyAndType(owner, WalletType.MAIN, currency)
            ?: throw OpexError.WalletNotFound.exception()
        val receiverWallet = walletManager.findWalletByOwnerAndCurrencyAndType(
            owner, WalletType.CASHOUT, currency
        ) ?: walletManager.createWallet(
            owner, Amount(currency, BigDecimal.ZERO), currency, WalletType.CASHOUT
        )
        val transferResultDetailed = transferManager.transfer(
            TransferCommand(
                sourceWallet,
                receiverWallet,
                Amount(currency, withdraw.amount + withdraw.appliedFee),
                null,
                withdrawBusinessReference(withdraw.withdrawUuid!!, WithdrawStatus.CREATED),
                if (withdraw.impersonated) TransferCategory.IMPERSONATED_WITHDRAW else TransferCategory.WITHDRAW_REQUEST,
                operationId = withdraw.withdrawUuid,
                transferMethod = withdraw.transferMethod,
                applicator = withdraw.applicator.takeIf { withdraw.impersonated }
            )
        )

        withdrawPersister.persist(withdraw.apply {
            withdraw.requestTransaction = transferResultDetailed.tx
            withdraw.status = WithdrawStatus.CREATED
            withdraw.lastUpdateDate = LocalDateTime.now()
        })

        // Internal withdrawals count toward the limit only once both movements have succeeded.
        if (withdraw.impersonated || withdraw.transferMethod != TransferMethod.INTERNAL)
            publishWithdrawEvent(withdraw, WithdrawStatus.CREATED)
        incrementWithdrawMetric()
        return withdraw
    }

    suspend fun publishWithdrawEvent(withdraw: Withdraw, withdrawStatus: WithdrawStatus, movement: TransferResult? = null) {
        val operationId = withdraw.withdrawUuid ?: withdraw.withdrawId?.toString()
        val lifecycleEventId = "withdraw-lifecycle:${operationId ?: "unknown"}:${withdrawStatus.name}"
        val transitionDate = withdraw.lastUpdateDate ?: withdraw.createDate
        val completionDate = if (withdrawStatus == WithdrawStatus.DONE) {
            withdraw.lastUpdateDate
        } else {
            null
        }
        val transferCategory = when (withdrawStatus) {
            WithdrawStatus.CREATED -> TransferCategory.WITHDRAW_REQUEST
            // A manual withdrawal by an admin never had a request. The transfer method cannot tell: a customer's own
            // request is also MANUALLY when its gateway is paid by hand.
            WithdrawStatus.DONE -> when {
                withdraw.transferMethod == TransferMethod.INTERNAL -> TransferCategory.INTERNAL_TRANSFER
                withdraw.requestTransaction == null -> TransferCategory.WITHDRAW_MANUALLY
                else -> TransferCategory.WITHDRAW_ACCEPT
            }
            WithdrawStatus.REJECTED -> TransferCategory.WITHDRAW_REJECT
            WithdrawStatus.CANCELED -> TransferCategory.WITHDRAW_CANCEL
            else -> null
        }?.let { if (withdraw.impersonated) TransferCategory.IMPERSONATED_WITHDRAW else it }
        val walletTransactionRef = when (withdrawStatus) {
            WithdrawStatus.CREATED, WithdrawStatus.ACCEPTED -> withdraw.requestTransaction
            WithdrawStatus.DONE, WithdrawStatus.REJECTED, WithdrawStatus.CANCELED -> withdraw.finalizedTransaction
            else -> null
        }
        val grossAmount = withdraw.amount + withdraw.appliedFee

        withdrawRequestEventSubmitter.send(
            uuid = withdraw.ownerUuid,
            withdrawId = withdraw.withdrawId,
            withdrawUuid = withdraw.withdrawUuid,
            lifecycleEventId = lifecycleEventId,
            walletTransactionRef = walletTransactionRef,
            businessReference = operationId?.let { withdrawBusinessReference(it, withdrawStatus) },
            currency = withdraw.currency,
            amount = grossAmount,
            principalAmount = withdraw.amount,
            appliedCustomerFee = withdraw.appliedFee,
            feeAsset = withdraw.currency,
            transferCategory = transferCategory?.name,
            withdrawStatus = withdrawStatus,
            createDate = withdraw.createDate,
            lifecycleTransitionDate = transitionDate,
            completionDate = completionDate,
            counterpartyReferenceId = withdraw.destTransactionRef,
            transferMethod = withdraw.transferMethod?.name,
            operationType = withdraw.withdrawType.name,
            applicator = withdraw.applicator,
            gatewayId = withdraw.gatewayUuid,
            network = withdraw.destNetwork,
            destinationAddress = withdraw.destAddress,
            destinationAsset = withdraw.destSymbol,
            destinationAmount = withdraw.destAmount,
            requestTransactionId = withdraw.requestTransaction,
            finalizedTransactionId = withdraw.finalizedTransaction,
            operationWalletId = withdraw.wallet.toString(),
            otpRequired = withdraw.otpRequired,
            statusReason = withdraw.statusReason,
            note = withdraw.destNote,
            attachment = withdraw.attachment,
            senderPartyId = movement?.sourceUuid ?: withdraw.ownerUuid,
            receiverPartyId = movement?.destUuid,
            senderWalletId = movement?.sourceWallet?.toString(),
            receiverWalletId = movement?.destWallet?.toString(),
            senderWalletType = movement?.sourceWalletType?.name,
            receiverWalletType = movement?.destWalletType?.name
        )
    }

    private fun withdrawBusinessReference(withdrawUuid: String, status: WithdrawStatus): String {
        return "wallet:withdraw:$withdrawUuid:${status.name}"
    }

    private fun incrementWithdrawMetric() {
        try {
            meterRegistry.counter("withdraw_request_event").increment()
        } catch (e: Exception) {
            logger.warn("error in incrementing withdraw_request_event counter", e)
        }
    }

    private fun ensureWithdrawPermission(
        withdrawType: WithdrawType?, method: TransferMethod?, currency: String, permissions: Set<String>
    ) {
        val required = when {
            withdrawType == null -> throw OpexError.WithdrawNotAllowed.exception()
            withdrawType == WithdrawType.ON_CHAIN -> Permissions.User.WITHDRAW_CRYPTO
            method == TransferMethod.INTERNAL && !internalTransfers.isFiat(currency) -> Permissions.User.WITHDRAW_CRYPTO
            else -> Permissions.User.WITHDRAW_FIAT
        }
        if (required !in permissions)
            throw OpexError.PermissionDenied.exception("Missing permission $required")
    }

    private suspend fun fetchWithdrawData(withdrawCommand: WithdrawCommand): GatewayData? {

        return withdrawCommand.gatewayUuid?.let { uuid ->

            gatewayService.fetchGateway(uuid, withdrawCommand.currency)?.let {

                when (it) {
                    is OnChainGatewayCommand -> {
                        withdrawCommand.currency = it.currencySymbol!!
                        withdrawCommand.destNetwork = it.chain
                        withdrawCommand.destSymbol = it.implementationSymbol!!
                        withdrawCommand.withdrawType = WithdrawType.ON_CHAIN
                        GatewayData(
                            it.isWithdrawActive ?: true && it.withdrawAllowed ?: true,
                            it.withdrawFee ?: BigDecimal.ZERO,
                            it.withdrawMin ?: BigDecimal.ZERO,
                            it.withdrawMax
                        )
                    }

                    is OffChainGatewayCommand -> {
                        withdrawCommand.currency = it.currencySymbol!!
                        withdrawCommand.destNetwork = it.transferMethod.name
                        withdrawCommand.withdrawType = WithdrawType.OFF_CHAIN
                        withdrawCommand.transferMethod = it.transferMethod
                        if (it.transferMethod == TransferMethod.INTERNAL) withdrawCommand.destSymbol = it.currencySymbol
                        GatewayData(
                            it.isWithdrawActive ?: true && it.withdrawAllowed ?: true,
                            it.withdrawFee ?: BigDecimal.ZERO,
                            it.withdrawMin ?: BigDecimal.ZERO,
                            it.withdrawMax
                        )
                    }

                    else -> {
                        throw OpexError.GatewayNotFount.exception()
                    }
                }
            } ?: throw OpexError.GatewayNotFount.exception()

            //After applying gateway concept in ope, we can remove this line and
            // use gatewayUUid instead of combination of symbol and network
        } ?: bcGatewayProxy.getWithdrawData(withdrawCommand.destSymbol!!, withdrawCommand.destNetwork!!)
    }

    @Transactional
    suspend fun acceptWithdraw(withdrawUuid: String, applicator: String): WithdrawActionResult {
        val withdraw =
            withdrawPersister.findByWithdrawUuid(withdrawUuid) ?: throw OpexError.WithdrawNotFound.exception()

        if (!withdraw.canBeAccepted()) throw OpexError.WithdrawCannotBeAccepted.exception()

        withdraw.status = WithdrawStatus.ACCEPTED
        withdraw.applicator = applicator
        withdraw.lastUpdateDate = LocalDateTime.now()
        val acceptedWithdraw = withdrawPersister.persist(withdraw)
        publishWithdrawEvent(acceptedWithdraw, WithdrawStatus.ACCEPTED)

        return WithdrawActionResult(withdrawUuid, WithdrawStatus.ACCEPTED)
    }


    @Transactional
    suspend fun cancelWithdraw(uuid: String, withdrawId: String, permissions: Set<String>? = null) {
        val withdraw = withdrawPersister.findByWithdrawUuid(withdrawId) ?: throw OpexError.WithdrawNotFound.exception()
        if (withdraw.ownerUuid != uuid) throw OpexError.Forbidden.exception()
        permissions?.let { ensureWithdrawPermission(withdraw.withdrawType, withdraw.transferMethod, withdraw.currency, it) }
        if (!withdraw.canBeCanceled()) throw OpexError.WithdrawCannotBeCanceled.exception()

        val currency = currencyService.fetchCurrency(FetchCurrency(symbol = withdraw.currency))
            ?: throw OpexError.CurrencyNotFound.exception()
        val owner = walletOwnerManager.findWalletOwner(uuid) ?: throw OpexError.WalletOwnerNotFound.exception()
        val sourceWallet = walletManager.findWalletByOwnerAndCurrencyAndType(owner, WalletType.CASHOUT, currency)
            ?: throw OpexError.WalletNotFound.exception()
        val receiverWallet = walletManager.findWalletByOwnerAndCurrencyAndType(owner, WalletType.MAIN, currency)
            ?: throw OpexError.WalletNotFound.exception()

        val transferResultDetailed = transferManager.transfer(
            TransferCommand(
                sourceWallet,
                receiverWallet,
                Amount(currency, withdraw.amount + withdraw.appliedFee),
                null,
                withdrawBusinessReference(withdraw.withdrawUuid ?: withdraw.withdrawId?.toString() ?: withdrawId, WithdrawStatus.CANCELED),
                if (withdraw.impersonated) TransferCategory.IMPERSONATED_WITHDRAW else TransferCategory.WITHDRAW_CANCEL,
                operationId = withdraw.withdrawUuid,
                transferMethod = withdraw.transferMethod,
                applicator = null
            )
        )
        val updatedWithdraw = withdrawPersister.persist(
            Withdraw(
                withdraw.withdrawId,
                withdraw.withdrawUuid,
                withdraw.ownerUuid,
                withdraw.currency,
                withdraw.wallet,
                withdraw.amount,
                withdraw.requestTransaction,
                transferResultDetailed.tx,
                withdraw.appliedFee,
                withdraw.destAmount,
                withdraw.destSymbol,
                withdraw.destAddress,
                withdraw.destNetwork,
                withdraw.destNote,
                withdraw.destTransactionRef,
                withdraw.statusReason,
                WithdrawStatus.CANCELED,
                withdraw.applicator,
                withdraw.withdrawType,
                withdraw.attachment,
                withdraw.createDate,
                LocalDateTime.now(),
                withdraw.transferMethod,
                withdraw.otpRequired,
                impersonated = withdraw.impersonated,
                gatewayUuid = withdraw.gatewayUuid
            )
        )

        publishWithdrawEvent(updatedWithdraw, WithdrawStatus.CANCELED, transferResultDetailed.transferResult)
    }

    @Transactional
    suspend fun rejectWithdraw(rejectCommand: WithdrawRejectCommand): WithdrawActionResult {
        val withdraw =
            withdrawPersister.findByWithdrawUuid(rejectCommand.withdrawId)
                ?: throw OpexError.WithdrawNotFound.exception()

        if (!withdraw.canBeRejected()) throw OpexError.WithdrawCannotBeRejected.exception()

        val sourceWallet = walletManager.findWalletById(withdraw.wallet) ?: throw OpexError.WalletNotFound.exception()
        val receiverWallet = walletManager.findWalletByOwnerAndCurrencyAndType(
            sourceWallet.owner, WalletType.MAIN, sourceWallet.currency
        ) ?: walletManager.createWallet(
            sourceWallet.owner, Amount(sourceWallet.currency, BigDecimal.ZERO), sourceWallet.currency, WalletType.MAIN
        )
        val transferResultDetailed = transferManager.transfer(
            TransferCommand(
                sourceWallet,
                receiverWallet,
                Amount(sourceWallet.currency, withdraw.amount + withdraw.appliedFee),
                rejectCommand.statusReason,
                withdrawBusinessReference(withdraw.withdrawUuid ?: withdraw.withdrawId?.toString() ?: rejectCommand.withdrawId, WithdrawStatus.REJECTED),
                if (withdraw.impersonated) TransferCategory.IMPERSONATED_WITHDRAW else TransferCategory.WITHDRAW_REJECT,
                operationId = withdraw.withdrawUuid,
                transferMethod = withdraw.transferMethod,
                applicator = rejectCommand.applicator
            )
        )
        val updatedWithdraw = withdrawPersister.persist(
            Withdraw(
                withdraw.withdrawId,
                withdraw.withdrawUuid,
                withdraw.ownerUuid,
                withdraw.currency,
                withdraw.wallet,
                withdraw.amount,
                withdraw.requestTransaction,
                transferResultDetailed.tx,
                withdraw.appliedFee,
                null,
                withdraw.destSymbol,
                withdraw.destAddress,
                withdraw.destNetwork,
                withdraw.destNote,
                null,
                rejectCommand.statusReason,
                WithdrawStatus.REJECTED,
                rejectCommand.applicator,
                withdraw.withdrawType,
                withdraw.attachment,
                withdraw.createDate,
                LocalDateTime.now(),
                withdraw.transferMethod,
                otpRequired = withdraw.otpRequired,
                impersonated = withdraw.impersonated,
                gatewayUuid = withdraw.gatewayUuid
            )
        )
        publishWithdrawEvent(updatedWithdraw, WithdrawStatus.REJECTED, transferResultDetailed.transferResult)

        return WithdrawActionResult(withdraw.withdrawUuid!!, WithdrawStatus.REJECTED)
    }

    @Transactional
    suspend fun doneWithdraw(doneCommand: WithdrawDoneCommand): WithdrawActionResult {
        val withdraw =
            withdrawPersister.findByWithdrawUuid(doneCommand.withdrawId) ?: throw OpexError.WithdrawNotFound.exception()
        if (!withdraw.canBeDone()) throw OpexError.WithdrawCannotBeDone.exception()

        val system = walletOwnerManager.findWalletOwner(systemUuid) ?: throw OpexError.WalletOwnerNotFound.exception()

        val sourceWallet = walletManager.findWalletById(withdraw.wallet) ?: throw OpexError.WalletNotFound.exception()
        val receiverWallet =
            walletManager.findWalletByOwnerAndCurrencyAndType(system, WalletType.MAIN, sourceWallet.currency)
                ?: walletManager.createWallet(
                    system, Amount(sourceWallet.currency, BigDecimal.ZERO), sourceWallet.currency, WalletType.MAIN
                )

        val transferResultDetailed = transferManager.transfer(
            TransferCommand(
                sourceWallet,
                receiverWallet,
                Amount(sourceWallet.currency, withdraw.amount + withdraw.appliedFee),
                null,
                withdrawBusinessReference(withdraw.withdrawUuid ?: withdraw.withdrawId?.toString() ?: doneCommand.withdrawId, WithdrawStatus.DONE),
                if (withdraw.impersonated) TransferCategory.IMPERSONATED_WITHDRAW else TransferCategory.WITHDRAW_ACCEPT,
                operationId = withdraw.withdrawUuid,
                transferMethod = withdraw.transferMethod,
                applicator = doneCommand.applicator
            )
        )

        val updateWithdraw = withdrawPersister.persist(
            Withdraw(
                withdraw.withdrawId,
                withdraw.withdrawUuid,
                withdraw.ownerUuid,
                withdraw.currency,
                withdraw.wallet,
                withdraw.amount,
                withdraw.requestTransaction,
                transferResultDetailed.tx,
                withdraw.appliedFee,
                doneCommand.destAmount ?: withdraw.amount,
                withdraw.destSymbol,
                withdraw.destAddress,
                withdraw.destNetwork,
                withdraw.destNote ?: doneCommand.destNote,
                doneCommand.destTransactionRef,
                null,
                WithdrawStatus.DONE,
                doneCommand.applicator,
                withdraw.withdrawType,
                doneCommand.attachment,
                withdraw.createDate,
                LocalDateTime.now(),
                withdraw.transferMethod,
                otpRequired = withdraw.otpRequired,
                impersonated = withdraw.impersonated,
                gatewayUuid = withdraw.gatewayUuid
            )
        )
        publishWithdrawEvent(updateWithdraw, WithdrawStatus.DONE, transferResultDetailed.transferResult)
        return WithdrawActionResult(updateWithdraw.withdrawUuid!!, WithdrawStatus.DONE)
    }

    suspend fun findWithdraw(withdrawUuid: String): WithdrawResponse? {
        return withdrawPersister.findWithdrawResponseById(withdrawUuid)
    }

    suspend fun findByCriteria(
        ownerUuid: String?,
        withdrawUuid: String?,
        currency: String?,
        destTxRef: String?,
        destAddress: String?,
        status: List<WithdrawStatus>,
        startTime: LocalDateTime?,
        endTime: LocalDateTime?,
        ascendingByTime: Boolean,
        offset: Int,
        size: Int,
    ): List<WithdrawAdminResponse> {
        return withdrawPersister.findByCriteria(
            ownerUuid,
            withdrawUuid,
            currency,
            destTxRef,
            destAddress,
            status,
            startTime,
            endTime,
            ascendingByTime,
            offset,
            size
        )
    }

    suspend fun findWithdrawHistory(
        uuid: String,
        currency: String?,
        startTime: LocalDateTime?,
        endTime: LocalDateTime?,
        limit: Int,
        offset: Int,
        ascendingByTime: Boolean? = false,
        status: WithdrawStatus?
    ): List<WithdrawResponse> {
        return withdrawPersister.findWithdrawHistory(
            uuid,
            currency,
            startTime,
            endTime,
            limit,
            offset,
            ascendingByTime,
            status
        )
    }

    suspend fun findWithdrawHistoryCount(
        uuid: String,
        currency: String?,
        startTime: LocalDateTime?,
        endTime: LocalDateTime?,
        status: WithdrawStatus?
    ): Long {
        return withdrawPersister.findWithdrawHistoryCount(uuid, currency, startTime, endTime, status)
    }

    suspend fun getWithdrawSummary(
        uuid: String,
        startTime: LocalDateTime?,
        endTime: LocalDateTime?,
        limit: Int?,
    ): List<TransactionSummary> {
        return withdrawPersister.getWithdrawSummary(
            uuid,
            startTime,
            endTime,
            limit,
        )
    }

    private suspend fun verifyOwnershipForWithdraw(token: String, withdrawCommand: WithdrawCommand) {
        if (withdrawCommand.withdrawType != WithdrawType.OFF_CHAIN) return

        val transferMethod = withdrawCommand.transferMethod
        val destAddress = withdrawCommand.destAddress

        val verified = when (transferMethod) {
            TransferMethod.CARD -> profileProxy.verifyBankAccountOwnership(
                token = token,
                cardNumber = destAddress,
                iban = null
            )

            TransferMethod.SHEBA -> profileProxy.verifyBankAccountOwnership(
                token = token,
                cardNumber = null,
                iban = destAddress
            )

            else -> return
        }

        if (!verified) when (transferMethod) {
            TransferMethod.CARD -> throw OpexError.CardOwnershipMismatch.exception()
            TransferMethod.SHEBA -> throw OpexError.IbanOwnershipMismatch.exception()
            else -> return
        }
    }

    private suspend fun validateUserWithdrawLimit(
        token: String,
        owner: WalletOwner,
        currency: String,
        amount: BigDecimal
    ) {
        if (!withdrawLimitEnabled) return
        if (owner.isLegal) return

        val roles = JwtUtils.extractRoles(token)
        val userRole = UserRole.getHighestRoleKeycloakName(roles) ?: UserRole.USER_1.keycloakName

        val canWithdraw = accountantProxy.canRequestWithdraw(owner.uuid, userRole, currency, amount)
        if (!canWithdraw) throw OpexError.WithdrawAmountExceeds.exception()
    }

    private suspend fun validateDestAddress(withdrawCommand: WithdrawCommand) {
        val network = withdrawCommand.destNetwork ?: return
        val addressRegex = bcGatewayProxy.getAddressRegex(network) ?: return
        if (!Regex(addressRegex).matches(withdrawCommand.destAddress)) {
            throw OpexError.InvalidWithdrawAddress.exception()
        }
    }
}
