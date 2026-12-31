package co.nilin.opex.wallet.core.spi

import co.nilin.opex.wallet.core.inout.ActionLimitCommand
import co.nilin.opex.wallet.core.model.*
import java.math.BigDecimal
import java.time.LocalDateTime

interface ActionLimitUsagePersister {
    suspend fun lockActionLimitUsage(actorUuid: String, action: LimitAction)
    suspend fun getActionLimitUsageSummary(
        actorUuid: String, action: LimitAction, period: LimitPeriod, since: LocalDateTime,
        quoteCurrency: String
    ): ActionLimitUsageSummary
    suspend fun hasActionLimitUsage(actorUuid: String, action: LimitAction, operationId: String): Boolean
    suspend fun saveActionLimitUsage(
        request: ActionLimitCommand,
        operationId: String,
        quoteCurrency: String,
        rate: BigDecimal?,
        now: LocalDateTime
    )
    suspend fun deleteActionLimitUsageBefore(before: LocalDateTime)

    suspend fun resetActionLimitUsage(
        actorUuid: String, action: LimitAction, period: LimitPeriod, periodStart: LocalDateTime,
        quoteCurrency: String, resetBy: String, now: LocalDateTime
    )
    suspend fun releaseWithdrawalLimitUsage(operationId: String, now: LocalDateTime)
}
