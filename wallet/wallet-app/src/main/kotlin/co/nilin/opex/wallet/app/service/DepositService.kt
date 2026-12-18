package co.nilin.opex.wallet.app.service

import co.nilin.opex.common.OpexError
import co.nilin.opex.common.security.Permissions
import co.nilin.opex.utility.error.data.OpexException
import co.nilin.opex.wallet.app.dto.ManualTransferRequest
import co.nilin.opex.wallet.app.dto.PaymentDepositRequest
import co.nilin.opex.wallet.app.dto.PaymentDepositResponse
import co.nilin.opex.wallet.core.inout.*
import co.nilin.opex.wallet.core.model.*
import co.nilin.opex.wallet.core.spi.*
import co.nilin.opex.wallet.ports.kafka.listener.model.PersonType
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.math.BigDecimal
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.*

@Service
class DepositService(
    private val walletOwnerManager: WalletOwnerManager,
    private val walletManager: WalletManager,
    private val depositPersister: DepositPersister,
    private val transferService: TransferService,
    private val traceDepositService: TraceDepositService,
    private val currencyServiceV2: CurrencyServiceV2,
    private val depositEventSubmitter: DepositEventSubmitter,
    private val transferManager: TransferManager,
    private val currencyService: CurrencyServiceManager,
    private val profileProxy: ProfileProxy,
    private val userAccessProxy: UserAccessProxy,
    @Value("\${app.deposit.snapshot.enabled:true}")
    private val depositSnapshotEnabled: Boolean
) : InternalDeposit {

    private val logger = LoggerFactory.getLogger(DepositService::class.java)

    // -------------------------------------------------------------------------
    // Helpers (NO LOGIC CHANGE)
    // -------------------------------------------------------------------------

    private suspend fun getOrCreateWalletOwner(ownerUuid: String): WalletOwner {
        return walletOwnerManager.findWalletOwner(ownerUuid)
            ?: walletOwnerManager.createWalletOwner(ownerUuid, "not set", "")
    }

    private suspend fun getOrCreateMainWallet(
        owner: WalletOwner,
        currency: CurrencyCommand
    ): Wallet {
        return walletManager.findWalletByOwnerAndCurrencyAndType(
            owner,
            WalletType.MAIN,
            currency
        ) ?: walletManager.createWallet(
            owner,
            Amount(currency, BigDecimal.ZERO),
            currency,
            WalletType.MAIN
        )
    }

    // -------------------------------------------------------------------------
    // Manual Deposit
    // -------------------------------------------------------------------------

    @Transactional
    suspend fun depositManually(
        symbol: String,
        receiverUuid: String,
        senderUuid: String,
        amount: BigDecimal,
        request: ManualTransferRequest,
    ): TransferResult? {

        logger.info(
            "deposit manually: $senderUuid to $receiverUuid on $symbol at ${LocalDateTime.now()}"
        )

        if (depositPersister.existsByTransactionRef(request.ref))
            throw OpexError.DuplicateDepositRef.exception()

        val gateway = currencyServiceV2
            .fetchCurrencyGateway(request.gatewayUuid, symbol)
            ?: throw OpexError.GatewayNotFount.exception()

        if (gateway !is OffChainGatewayCommand || gateway.transferMethod != TransferMethod.MANUALLY) {
            throw OpexError.GatewayNotFount.exception()
        }

        walletOwnerManager.findWalletOwner(senderUuid)
            ?.level
            ?: throw OpexException(OpexError.WalletOwnerNotFound)

        walletOwnerManager.findWalletOwner(receiverUuid)
            ?.level
            ?: walletOwnerManager.createWalletOwner(receiverUuid, "not set", PersonType.NATURAL.name).level

        return deposit(
            symbol = symbol,
            receiverUuid = receiverUuid,
            receiverWalletType = WalletType.MAIN,
            senderUuid = senderUuid,
            amount = amount,
            description = request.description,
            transferRef = request.ref,
            chain = null,
            attachment = request.attachment,
            depositType = DepositType.OFF_CHAIN,
            gatewayUuid = request.gatewayUuid,
            transferMethod = TransferMethod.MANUALLY,
            applicator = senderUuid
        )
    }
    // -------------------------------------------------------------------------
    // Manual Deposit
    // -------------------------------------------------------------------------

    @Transactional
    suspend fun processExternalDeposit(
        request: DepositWebhookRequest
    ): DepositWebhookResponse {

        val sourceDescription = when {
            !request.sourceIban.isNullOrBlank() -> "iban: ${request.sourceIban}"
            !request.sourceDepositNumber.isNullOrBlank() -> "source: ${request.sourceDepositNumber}"
            !request.externalIdentifier.isNullOrBlank() -> "payId: ${request.externalIdentifier}"
            else -> null
        }
        logger.info(
            "New incoming deposit request : $ to $sourceDescription on ${request.symbol} at ${LocalDateTime.now()}"
        )
        val receiverUuid = when {

            !request.sourceIban.isNullOrBlank() -> profileProxy.findAccountOwner(iban = request.sourceIban)
                ?: throw OpexError.IdentifierNotFound.exception(
                    "Deposit IBAN ${request.sourceIban} not found"
                )

            !request.sourceDepositNumber.isNullOrBlank() -> profileProxy.findAccountOwner(request.sourceDepositNumber!!)
                ?: throw OpexError.IdentifierNotFound.exception(
                    "Deposit account ${request.sourceDepositNumber} not found"
                )

            !request.externalIdentifier.isNullOrBlank() -> walletOwnerManager.findWalletOwnerByExternalIdentifier(
                request.externalIdentifier!!
            )?.uuid ?: throw OpexError.IdentifierNotFound.exception(
                "Identifier ${request.externalIdentifier} not found"
            )

            else -> throw OpexError.IdentifierNotFound.exception("Deposit identifier not found")
        }
        //todo to have meaningful transfer labels in deposits section we have added BANK_DEPOSIT to cover sheba and account transfers in this service
        with(request) {
            deposit(
                symbol = symbol,
                receiverUuid = receiverUuid,
                receiverWalletType = WalletType.MAIN,
                senderUuid = walletOwnerManager.systemUuid,
                amount = amount,
                description = "Transfer to $destDepositNumber at $date, $sourceDescription",
                transferRef = referenceNumber,
                chain = null,
                attachment = null,
                depositType = DepositType.OFF_CHAIN,
                gatewayUuid = null,
                transferMethod = TransferMethod.BANK_DEPOSIT,
                applicator = null,
                sourceAddress = sourceIban ?: sourceDepositNumber,
            )
        }
        return DepositWebhookResponse(request.referenceNumber, DepositStatus.DONE.name, false)
    }


    @Transactional
    override suspend fun creditInternal(withdraw: Withdraw, receiverUuid: String): TransferResultDetailed {
        val sender = walletManager.findWalletById(withdraw.wallet) ?: throw OpexError.WalletNotFound.exception()
        val receiver = getOrCreateWalletOwner(receiverUuid)
        val destination = getOrCreateMainWallet(receiver, sender.currency)
        val reference = "wallet:withdraw:${withdraw.withdrawUuid}:DONE"
        val deposit = depositPersister.persist(
            Deposit(
                ownerUuid = receiver.uuid,
                depositUuid = UUID.randomUUID().toString(),
                currency = withdraw.currency,
                amount = withdraw.amount,
                acceptedFee = BigDecimal.ZERO,
                appliedFee = BigDecimal.ZERO,
                sourceSymbol = withdraw.currency,
                network = withdraw.destNetwork,
                transactionRef = reference,
                status = DepositStatus.DONE,
                depositType = DepositType.OFF_CHAIN,
                attachment = null,
                transferMethod = TransferMethod.INTERNAL,
                gatewayUuid = withdraw.gatewayUuid
            )
        )
        val movement = transferManager.transfer(
            TransferCommand(
                sender, destination, Amount(sender.currency, withdraw.amount),
                TransferCategory.INTERNAL_TRANSFER.name, reference, TransferCategory.INTERNAL_TRANSFER,
                operationId = withdraw.withdrawUuid, transferMethod = TransferMethod.INTERNAL
            )
        )
        publishDepositEvent(
            deposit, movement.tx, TransferCategory.INTERNAL_TRANSFER, LocalDateTime.now(), movement.transferResult
        )
        return movement
    }

    // -------------------------------------------------------------------------
    // Core Deposit
    // -------------------------------------------------------------------------

    @Transactional
    suspend fun deposit(
        symbol: String,
        receiverUuid: String,
        receiverWalletType: WalletType,
        senderUuid: String?,
        amount: BigDecimal,
        description: String?,
        transferRef: String?,
        chain: String?,
        attachment: String?,
        depositType: DepositType,
        gatewayUuid: String?,
        transferMethod: TransferMethod?,
        applicator: String?,
        sourceAddress: String? = null,
    ): TransferResult? {

        logger.info(
            "A ${depositType.name} deposit tx on $symbol-$chain was received for $receiverUuid ......."
        )

        val depositCommand = Deposit(
            ownerUuid = receiverUuid,
            depositUuid = UUID.randomUUID().toString(),
            currency = symbol,
            amount = amount,
            sourceSymbol = symbol,
            sourceAddress = sourceAddress,
            note = description,
            transactionRef = transferRef,
            status = DepositStatus.DONE,
            depositType = depositType,
            network = chain,
            attachment = attachment,
            transferMethod = transferMethod,
            applicator = applicator,
            gatewayUuid = gatewayUuid
        )

        val gatewayData = fetchDepositData(
            gatewayUuid = gatewayUuid,
            symbol = symbol,
            depositType = depositType,
            depositCommand = depositCommand
        )

        if (depositCommand.depositType != depositType) {
            throw OpexError.GatewayNotFount.exception()
        }

        val isValid = isValidDeposit(depositCommand, gatewayData) && hasDepositPermission(depositCommand)
        if (!isValid) {
            logger.info(
                "An invalid deposit command : $symbol-$chain-$receiverUuid-$amount"
            )
            depositCommand.status = DepositStatus.INVALID
        }

        if (!isValid) {
            val invalidDeposit = traceDepositService.saveDepositInNewTransaction(depositCommand)
            publishDepositEvent(invalidDeposit, lifecycleTransitionDate = LocalDateTime.now())
            return null
        }
        val persistedDeposit = depositPersister.persist(depositCommand)

        logger.info(
            "Going to charge wallet on a ${depositType.name} deposit event :" +
                    "$symbol-$chain-$receiverUuid-$amount"
        )

        val (actualSenderUuid, transferCategory) =
            if (
                senderUuid != null &&
                depositType == DepositType.OFF_CHAIN &&
                transferMethod == TransferMethod.MANUALLY
            ) {
                senderUuid to TransferCategory.DEPOSIT_MANUALLY
            } else {
                walletOwnerManager.systemUuid to TransferCategory.DEPOSIT
            }

        val transferResultDetailed = transferService.transfer(
            symbol = symbol,
            senderWalletType = WalletType.MAIN,
            senderUuid = actualSenderUuid,
            receiverWalletType = receiverWalletType,
            receiverUuid = receiverUuid,
            amount = amount,
            description = description,
            transferRef = transferRef,
            transferCategory = transferCategory,
            operationId = depositCommand.depositUuid,
            transferMethod = depositCommand.transferMethod,
            applicator = depositCommand.applicator
        )

        publishDepositEvent(
            deposit = persistedDeposit,
            walletTransactionRef = transferResultDetailed.tx,
            transferCategory = transferCategory,
            lifecycleTransitionDate = LocalDateTime.now(),
            movement = transferResultDetailed.transferResult
        )
        return transferResultDetailed.transferResult
    }

    // -------------------------------------------------------------------------
    // Validation & Gateway
    // -------------------------------------------------------------------------

    fun isValidDeposit(deposit: Deposit, gatewayData: GatewayData): Boolean {
        return deposit.transferMethod == TransferMethod.MANUALLY || (gatewayData.isEnabled &&
                deposit.amount >= gatewayData.minimum &&
                deposit.amount <= gatewayData.maximum)
    }

    suspend fun hasDepositPermission(deposit: Deposit): Boolean {
        val required = when {
            deposit.depositType == DepositType.ON_CHAIN -> Permissions.User.DEPOSIT_CRYPTO
            deposit.transferMethod == TransferMethod.MANUALLY ||
                    deposit.transferMethod == TransferMethod.REWARD ||
                    deposit.transferMethod == TransferMethod.VOUCHER -> return true
            else -> Permissions.User.DEPOSIT_FIAT
        }
        val granted = required in userAccessProxy.getPermissions(deposit.ownerUuid)
        if (!granted)
            logger.info("Deposit of ${deposit.ownerUuid} on ${deposit.currency} is invalid: missing permission $required")
        return granted
    }

    suspend fun fetchDepositData(
        gatewayUuid: String?,
        symbol: String,
        depositType: DepositType,
        depositCommand: Deposit,
    ): GatewayData {

        if (gatewayUuid == null) {
            return GatewayData(true, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.valueOf(Long.MAX_VALUE))
        }

        val gateway = currencyServiceV2
            .fetchCurrencyGateway(gatewayUuid, symbol)
            ?: throw OpexError.GatewayNotFount.exception()

        return when (gateway) {

            is OnChainGatewayCommand -> {
                depositCommand.depositType = DepositType.ON_CHAIN
                depositCommand.currency = gateway.currencySymbol!!
                depositCommand.network = gateway.chain

                GatewayData(
                    gateway.isDepositActive ?: true && gateway.depositAllowed ?: true,
                    BigDecimal.ZERO,
                    gateway.depositMin ?: BigDecimal.ZERO,
                    gateway.depositMax
                )
            }

            is OffChainGatewayCommand -> {
                depositCommand.depositType = DepositType.OFF_CHAIN
                depositCommand.currency = gateway.currencySymbol!!
                depositCommand.network = null
                depositCommand.transferMethod = gateway.transferMethod

                GatewayData(
                    gateway.isDepositActive ?: true && gateway.depositAllowed ?: true,
                    BigDecimal.ZERO,
                    gateway.depositMin ?: BigDecimal.ZERO,
                    gateway.depositMax
                )
            }

            else -> throw OpexError.GatewayNotFount.exception()
        }
    }

    // -------------------------------------------------------------------------
    // Queries
    // -------------------------------------------------------------------------

    suspend fun findDepositHistory(
        uuid: String,
        symbol: String?,
        startTime: LocalDateTime?,
        endTime: LocalDateTime?,
        limit: Int?,
        size: Int?,
        ascendingByTime: Boolean?,
    ): List<DepositResponse> =
        depositPersister
            .findDepositHistory(uuid, symbol, startTime, endTime, limit, size, ascendingByTime)
            .map {
                DepositResponse(
                    it.depositUuid,
                    it.ownerUuid,
                    it.currency,
                    it.amount,
                    it.network,
                    it.note,
                    it.transactionRef,
                    it.sourceAddress,
                    it.status,
                    it.depositType,
                    it.attachment,
                    it.createDate,
                    it.transferMethod
                )
            }

    suspend fun getDepositHistoryCount(
        uuid: String,
        symbol: String?,
        startTime: LocalDateTime?,
        endTime: LocalDateTime?,
    ): Long =
        depositPersister.getDepositHistoryCount(uuid, symbol, startTime, endTime)

    suspend fun searchDeposit(
        ownerUuid: String?,
        symbol: String?,
        sourceAddress: String?,
        transactionRef: String?,
        startTime: LocalDateTime?,
        endTime: LocalDateTime?,
        status: List<DepositStatus>?,
        offset: Int?,
        size: Int?,
        ascendingByTime: Boolean?,
    ): List<DepositAdminResponse> =
        depositPersister.findByCriteria(
            ownerUuid,
            symbol,
            sourceAddress,
            transactionRef,
            startTime,
            endTime,
            status,
            offset,
            size,
            ascendingByTime
        )

    suspend fun getDepositSummary(
        uuid: String,
        startTime: LocalDateTime?,
        endTime: LocalDateTime?,
        limit: Int?,
    ): List<TransactionSummary> =
        depositPersister.getDepositSummary(uuid, startTime, endTime, limit)

    // -------------------------------------------------------------------------
    // Payment Deposit
    // -------------------------------------------------------------------------

    @Transactional
    suspend fun commitPaymentDeposit(
        request: PaymentDepositRequest
    ): PaymentDepositResponse {

        val currency = currencyService
            .fetchCurrency(FetchCurrency(symbol = request.currency))
            ?: throw OpexError.CurrencyNotFound.exception()

        val sourceOwner = walletOwnerManager
            .findWalletOwner(walletOwnerManager.systemUuid)
            ?: throw OpexError.WalletOwnerNotFound.exception()

        val sourceWallet = getOrCreateMainWallet(sourceOwner, currency)

        val receiverOwner = getOrCreateWalletOwner(request.userId)
        val receiverWallet = getOrCreateMainWallet(receiverOwner, currency)

        val deposit = Deposit(
            ownerUuid = receiverOwner.uuid,
            depositUuid = UUID.randomUUID().toString(),
            currency = currency.symbol,
            amount = request.amount,
            note = request.description,
            transactionRef = request.reference,
            status = DepositStatus.DONE,
            depositType = DepositType.OFF_CHAIN,
            network = null,
            attachment = null,
            transferMethod = request.transferMethod

        )

        if (!hasDepositPermission(deposit)) {
            deposit.status = DepositStatus.INVALID
            traceDepositService.saveDepositInNewTransaction(deposit)
            return PaymentDepositResponse(false)
        }


        val transferResultDetailed = transferManager.transfer(
            TransferCommand(
                sourceWallet,
                receiverWallet,
                Amount(currency, request.amount),
                request.description,
                request.reference,
                TransferCategory.DEPOSIT,
                operationId = deposit.depositUuid,
                transferMethod = request.transferMethod
            )
        )

        val persistedDeposit = depositPersister.persist(deposit)
        publishDepositEvent(
            deposit = persistedDeposit,
            walletTransactionRef = transferResultDetailed.tx,
            transferCategory = TransferCategory.DEPOSIT,
            lifecycleTransitionDate = LocalDateTime.now(),
            movement = transferResultDetailed.transferResult
        )
        return PaymentDepositResponse(true)
    }

    // -------------------------------------------------------------------------
    // Events
    // -------------------------------------------------------------------------

    suspend fun publishDepositEvent(
        deposit: Deposit,
        walletTransactionRef: String? = null,
        transferCategory: TransferCategory? = null,
        lifecycleTransitionDate: LocalDateTime? = null,
        movement: TransferResult? = null
    ) {
        if (depositSnapshotEnabled) {
            val creationDate = LocalDateTime.ofInstant(deposit.createDate.toInstant(), ZoneId.systemDefault())
            val operationId = deposit.depositUuid
            val status = deposit.status.name
            val transition = lifecycleTransitionDate
            val completionDate = if (deposit.status == DepositStatus.DONE) transition else null
            depositEventSubmitter.send(
                uuid = deposit.ownerUuid,
                depositRef = deposit.transactionRef,
                depositUuid = operationId,
                lifecycleEventId = "deposit-lifecycle:$operationId:$status",
                walletTransactionRef = walletTransactionRef,
                businessReference = deposit.transactionRef,
                currency = deposit.currency,
                amount = deposit.amount,
                principalAmount = deposit.amount,
                appliedCustomerFee = deposit.appliedFee,
                feeAsset = deposit.currency,
                transferCategory = transferCategory?.name,
                status = status,
                createDate = creationDate,
                lifecycleTransitionDate = transition,
                completionDate = completionDate,
                depositId = deposit.id,
                transferMethod = deposit.transferMethod?.name,
                operationType = deposit.depositType.name,
                applicator = deposit.applicator,
                gatewayId = deposit.gatewayUuid,
                network = deposit.network,
                sourceAddress = deposit.sourceAddress,
                sourceSymbol = deposit.sourceSymbol,
                acceptedFee = deposit.acceptedFee,
                note = deposit.note,
                attachment = deposit.attachment,
                senderPartyId = movement?.sourceUuid,
                receiverPartyId = movement?.destUuid ?: deposit.ownerUuid,
                senderWalletId = movement?.sourceWallet?.toString(),
                receiverWalletId = movement?.destWallet?.toString(),
                senderWalletType = movement?.sourceWalletType?.name,
                receiverWalletType = movement?.destWalletType?.name
            )
        }
    }
}
