package co.nilin.opex.wallet.ports.kafka.listener.submitter

import co.nilin.opex.wallet.core.model.AccountingTransactionEvent
import co.nilin.opex.wallet.core.spi.AccountingTransactionEventSubmitter
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.kafka.core.KafkaTemplate
import org.springframework.stereotype.Component

@Component
@ConditionalOnProperty(name = ["app.accounting.event.enabled"], havingValue = "true", matchIfMissing = true)
class AccountingTransactionSubmitter(
    @Qualifier("accountingTransactionKafkaTemplate")
    private val template: KafkaTemplate<String, AccountingTransactionEvent>
) : AccountingTransactionEventSubmitter {

    private fun messageKey(event: AccountingTransactionEvent): String =
        event.perspectivePartyId?.takeIf { it.isNotBlank() } ?: event.userId

    override suspend fun send(event: AccountingTransactionEvent) {
        // Keyed by the party the movement is recorded for, so one party's movements
        // stay on one partition and are consumed in the order they were produced.
        template.sendAfterCommit("accounting_transactions", messageKey(event), event, "tx:${event.txId}")
    }
}
