package co.nilin.opex.wallet.core.service

import co.nilin.opex.wallet.core.inout.*
import co.nilin.opex.wallet.core.model.*
import co.nilin.opex.wallet.core.spi.*
import java.time.LocalDateTime
import java.time.ZoneId

suspend fun WithdrawRequestEventSubmitter.publishWithdrawal(withdraw: Withdraw, withdrawStatus: WithdrawStatus, movement: TransferResult? = null) {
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

    send(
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

internal fun withdrawBusinessReference(withdrawUuid: String, status: WithdrawStatus): String {
    return "wallet:withdraw:$withdrawUuid:${status.name}"
}

suspend fun DepositEventSubmitter.publishDeposit(
    depositSnapshotEnabled: Boolean,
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
        send(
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
