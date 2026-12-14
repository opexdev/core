package co.nilin.opex.wallet.ports.kafka.listener.submitter

import co.nilin.opex.wallet.core.spi.DepositEventSubmitter
import co.nilin.opex.wallet.ports.kafka.listener.model.DepositEvent
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.kafka.core.KafkaTemplate
import org.springframework.stereotype.Component
import java.math.BigDecimal
import java.time.LocalDateTime

@Component
@ConditionalOnProperty(name = ["app.deposit.snapshot.enabled"], havingValue = "true")
class DepositSubmitter(
    @Qualifier("depositKafkaTemplate") private val template: KafkaTemplate<String, DepositEvent>
) : DepositEventSubmitter {

    override suspend fun send(
        uuid: String,
        depositRef: String?,
        depositUuid: String?,
        lifecycleEventId: String?,
        walletTransactionRef: String?,
        businessReference: String?,
        currency: String,
        amount: BigDecimal,
        principalAmount: BigDecimal?,
        appliedCustomerFee: BigDecimal?,
        feeAsset: String?,
        transferCategory: String?,
        status: String?,
        createDate: LocalDateTime?,
        lifecycleTransitionDate: LocalDateTime?,
        completionDate: LocalDateTime?,
        depositId: Long?,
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
        acceptedFee: BigDecimal?,
        sourceSymbol: String?,
        sourceAddress: String?
    ) {
        val event = DepositEvent(
            uuid = uuid,
            depositRef = depositRef,
            depositUuid = depositUuid,
            lifecycleEventId = lifecycleEventId,
            walletTransactionRef = walletTransactionRef,
            businessReference = businessReference,
            currency = currency,
            amount = amount,
            principalAmount = principalAmount,
            appliedCustomerFee = appliedCustomerFee,
            feeAsset = feeAsset,
            transferCategory = transferCategory,
            status = status,
            createDate = createDate,
            lifecycleTransitionDate = lifecycleTransitionDate,
            completionDate = completionDate,
            depositId = depositId,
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
            acceptedFee = acceptedFee,
            sourceSymbol = sourceSymbol,
            sourceAddress = sourceAddress
        )
        // Keyed per operation (not per status) so every state of one deposit lands on the same
        // partition in order. The lifecycle identity stays in the payload (lifecycleEventId).
        val messageKey = "deposit:${depositUuid ?: depositRef ?: uuid}"
        template.sendAfterCommit(
            "deposit",
            messageKey,
            event,
            lifecycleEventId ?: messageKey
        )
    }
}