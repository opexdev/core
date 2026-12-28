package co.nilin.opex.wallet.app.scheduler

import co.nilin.opex.wallet.core.service.ActionLimitService
import kotlinx.coroutines.runBlocking
import org.slf4j.LoggerFactory
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Service

@Service
class ActionLimitUsageCleanupJob(
    private val actionLimitService: ActionLimitService
) {

    private val logger = LoggerFactory.getLogger(ActionLimitUsageCleanupJob::class.java)

    @Scheduled(cron = "0 0 3 * * ?", zone = "\${app.action-limit.time-zone:Asia/Tehran}")
    fun deleteExpiredActionLimitUsage() {
        runBlocking {
            try {
                actionLimitService.deleteExpiredActionLimitUsage()
            } catch (e: Exception) {
                logger.error("Action limit usage cleanup failed: ${e.message}", e)
            }
        }
    }
}
