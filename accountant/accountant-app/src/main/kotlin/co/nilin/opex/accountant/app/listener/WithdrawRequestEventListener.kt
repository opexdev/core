package co.nilin.opex.accountant.app.listener

import co.nilin.opex.accountant.core.spi.UserWithdrawVolumePersister
import co.nilin.opex.accountant.core.model.WithdrawStatus
import co.nilin.opex.accountant.ports.kafka.listener.inout.WithdrawRequestEvent
import co.nilin.opex.accountant.ports.kafka.listener.spi.WithdrawRequestListener
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component

@Component
class WithdrawRequestEventListener(private val userWithdrawVolumePersister: UserWithdrawVolumePersister) :
    WithdrawRequestListener {

    private val logger = LoggerFactory.getLogger(WithdrawRequestEventListener::class.java)
    val scope = CoroutineScope(Dispatchers.IO)
    override fun id(): String {
        return "WithdrawRequestEventListener"
    }

    override fun onEvent(
        event: WithdrawRequestEvent,
        partition: Int,
        offset: Long,
        timestamp: Long
    ) {
        logger.info("==========================================================================")
        logger.info("Incoming WithdrawRequest event: $event")
        logger.info("==========================================================================")
        if (!affectsVolume(event)) return
        scope.launch {
            userWithdrawVolumePersister.update(event.uuid, event.currency, event.amount, event.createDate, event.status)
        }
    }

    /**
     * A withdrawal counts once, from CREATED (after the OTP), and is released by CANCELED or REJECTED.
     * REQUESTED is before the OTP. ACCEPTED and PROCESSING only move an already counted withdrawal forward.
     * DONE counts only for manual withdrawals: they have no request transaction, because they never pass through CREATED.
     */
    private fun affectsVolume(event: WithdrawRequestEvent): Boolean = when (event.status) {
        WithdrawStatus.CREATED, WithdrawStatus.CANCELED, WithdrawStatus.REJECTED -> true
        WithdrawStatus.DONE -> event.requestTransactionId == null
        WithdrawStatus.REQUESTED, WithdrawStatus.ACCEPTED, WithdrawStatus.PROCESSING -> false
    }

}
