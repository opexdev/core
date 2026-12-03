package co.nilin.opex.api.ports.proxy.data

import co.nilin.opex.api.core.inout.ExternalOperationRequest
import co.nilin.opex.api.core.inout.ExternalOperationType
import java.math.BigDecimal

/** Body of POST /admin/v1/external-operations on accounting-report; occurredAt is an ISO local date-time in UTC. */
data class ExternalOperationCommandBody(
    val platform: String,
    val account: String?,
    val type: ExternalOperationType,
    val currency: String,
    val amount: BigDecimal,
    val quoteCurrency: String?,
    val price: BigDecimal?,
    val total: BigDecimal?,
    val fee: BigDecimal,
    val feeCurrency: String?,
    val network: String?,
    val sourceAddress: String?,
    val destinationAddress: String?,
    val txHash: String?,
    val externalReference: String?,
    val relatedOperationId: String?,
    val note: String?,
    val occurredAt: String
) {
    companion object {
        fun of(request: ExternalOperationRequest, occurredAt: String) = ExternalOperationCommandBody(
            platform = request.platform,
            account = request.account,
            type = request.type,
            currency = request.currency,
            amount = request.amount,
            quoteCurrency = request.quoteCurrency,
            price = request.price,
            total = request.total,
            fee = request.fee,
            feeCurrency = request.feeCurrency,
            network = request.network,
            sourceAddress = request.sourceAddress,
            destinationAddress = request.destinationAddress,
            txHash = request.txHash,
            externalReference = request.externalReference,
            relatedOperationId = request.relatedOperationId,
            note = request.note,
            occurredAt = occurredAt
        )
    }
}
