package co.nilin.opex.wallet.ports.kafka.listener.submitter

import co.nilin.opex.wallet.core.model.WithdrawStatus
import co.nilin.opex.wallet.core.spi.WithdrawRequestEventSubmitter
import co.nilin.opex.wallet.ports.kafka.listener.model.WithdrawRequestEvent
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.kafka.core.KafkaTemplate
import org.springframework.stereotype.Component
import java.math.BigDecimal
import java.time.LocalDateTime

@Component
@ConditionalOnProperty(name = ["app.withdraw.event.enabled"], havingValue = "true", matchIfMissing = true)
class WithdrawRequestSubmitter(
    @Qualifier("withdrawRequestKafkaTemplate") private val template: KafkaTemplate<String?, WithdrawRequestEvent>
) :
    WithdrawRequestEventSubmitter {

    override suspend fun send(
        uuid: String,
        withdrawId: Long?,
        withdrawUuid: String?,
        lifecycleEventId: String?,
        walletTransactionRef: String?,
        businessReference: String?,
        currency: String,
        amount: BigDecimal,
        principalAmount: BigDecimal?,
        appliedCustomerFee: BigDecimal?,
        feeAsset: String?,
        transferCategory: String?,
        withdrawStatus: WithdrawStatus,
        createDate: LocalDateTime,
        lifecycleTransitionDate: LocalDateTime?,
        completionDate: LocalDateTime?,
        counterpartyReferenceId: String?,
        transferMethod: String?,
        operationType: String?,
        applicator: String?,
        gatewayId: String?,
        network: String?,
        note: String?,
        attachment: String?,
        senderPartyId: String?,
        receiverPartyId: String?,
        senderWalletId: String?,
        receiverWalletId: String?,
        senderWalletType: String?,
        receiverWalletType: String?,
        destinationAddress: String?,
        destinationAsset: String?,
        destinationAmount: BigDecimal?,
        statusReason: String?,
        requestTransactionId: String?,
        finalizedTransactionId: String?,
        operationWalletId: String?,
        otpRequired: Int?
    ) {
        val event = WithdrawRequestEvent(
            uuid = uuid,
            withdrawId = withdrawId,
            withdrawUuid = withdrawUuid,
            lifecycleEventId = lifecycleEventId,
            walletTransactionRef = walletTransactionRef,
            businessReference = businessReference,
            currency = currency,
            amount = amount,
            principalAmount = principalAmount,
            appliedCustomerFee = appliedCustomerFee,
            feeAsset = feeAsset,
            transferCategory = transferCategory,
            status = withdrawStatus,
            createDate = createDate,
            lifecycleTransitionDate = lifecycleTransitionDate,
            completionDate = completionDate,
            counterpartyReferenceId = counterpartyReferenceId,
            transferMethod = transferMethod,
            operationType = operationType,
            applicator = applicator,
            gatewayId = gatewayId,
            network = network,
            note = note,
            attachment = attachment,
            senderPartyId = senderPartyId,
            receiverPartyId = receiverPartyId,
            senderWalletId = senderWalletId,
            receiverWalletId = receiverWalletId,
            senderWalletType = senderWalletType,
            receiverWalletType = receiverWalletType,
            destinationAddress = destinationAddress,
            destinationAsset = destinationAsset,
            destinationAmount = destinationAmount,
            statusReason = statusReason,
            requestTransactionId = requestTransactionId,
            finalizedTransactionId = finalizedTransactionId,
            operationWalletId = operationWalletId,
            otpRequired = otpRequired
        )
        // Keyed per operation (not per status) so every state of one withdrawal lands on the same
        // partition in order. The lifecycle identity stays in the payload (lifecycleEventId).
        val messageKey = "withdraw:${withdrawId ?: uuid}"
        template.sendAfterCommit(
            "withdraw_request",
            messageKey,
            event,
            lifecycleEventId ?: messageKey
        )
    }
}