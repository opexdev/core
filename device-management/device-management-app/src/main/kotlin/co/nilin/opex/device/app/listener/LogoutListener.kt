package co.nilin.opex.device.app.listener


import co.nilin.opex.device.core.data.LogoutEvent
import co.nilin.opex.device.core.service.SessionService
import co.nilin.opex.device.core.spi.LogoutEventListener
import kotlinx.coroutines.runBlocking
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component


@Component
class LogoutListener(private val sessionService: SessionService) : LogoutEventListener {


    private val logger = LoggerFactory.getLogger(LogoutListener::class.java)


    override fun id(): String {
        return "LogoutListener"
    }

    override fun onEvent(
        event: LogoutEvent,
        partition: Int, offset: Long, timestamp: Long, eventId: String
    ) {
        logger.info("==========================================================================")
        logger.info("Incoming logout event: $event")
        logger.info("==========================================================================")
        runBlocking {
            sessionService.logoutSession(event)
        }
        logger.info("Logout processed for user {}", event.uuid)

    }


}
