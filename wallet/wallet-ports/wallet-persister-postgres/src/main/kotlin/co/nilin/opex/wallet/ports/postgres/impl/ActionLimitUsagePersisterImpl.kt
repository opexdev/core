package co.nilin.opex.wallet.ports.postgres.impl

import co.nilin.opex.wallet.core.inout.ActionLimitCommand
import co.nilin.opex.wallet.core.model.*
import co.nilin.opex.wallet.core.service.ActionLimitCalendar
import co.nilin.opex.wallet.core.spi.ActionLimitUsagePersister
import co.nilin.opex.wallet.ports.postgres.dao.ActionLimitUsageRepository
import co.nilin.opex.wallet.ports.postgres.model.ActionLimitUsageModel
import kotlinx.coroutines.reactive.awaitFirst
import org.springframework.stereotype.Component
import java.math.BigDecimal
import java.time.LocalDateTime

@Component
class ActionLimitUsagePersisterImpl(
    private val repository: ActionLimitUsageRepository,
    private val actionLimitCalendar: ActionLimitCalendar
) : ActionLimitUsagePersister {
    override suspend fun lockActionLimitUsage(actorUuid: String, action: LimitAction) {
        repository.lockActionLimitUsage("action-limit:$action:$actorUuid").awaitFirst()
    }

    override suspend fun getActionLimitUsageSummary(
        actorUuid: String, action: LimitAction, period: LimitPeriod, since: LocalDateTime,
        quoteCurrency: String
    ) = repository.getActionLimitUsageSummary(actorUuid, action.name, period.name, since,
        quoteCurrency).awaitFirst()

    override suspend fun hasActionLimitUsage(actorUuid: String, action: LimitAction, operationId: String) =
        repository.hasActionLimitUsage(actorUuid, action.name, operationId).awaitFirst()

    override suspend fun saveActionLimitUsage(
        request: ActionLimitCommand,
        operationId: String,
        quoteCurrency: String,
        rate: BigDecimal?,
        now: LocalDateTime
    ) {
        val usage = ActionLimitUsageModel(
            id = null,
            actorUuid = request.actorUuid,
            action = request.action,
            operationId = operationId,
            currency = request.currency,
            amount = request.amount,
            quoteCurrency = quoteCurrency,
            conversionRate = rate,
            createdAt = now
        )
        val saved = repository.save(usage).awaitFirst()
        repository.addActionLimitTotals(requireNotNull(saved.id),
            actionLimitCalendar.getPeriodStart(LimitPeriod.DAY, now),
            actionLimitCalendar.getPeriodStart(LimitPeriod.WEEK, now),
            actionLimitCalendar.getPeriodStart(LimitPeriod.MONTH, now)).awaitFirst()
    }

    override suspend fun deleteActionLimitUsageBefore(before: LocalDateTime) {
        repository.deleteActionLimitUsageBefore(before).awaitFirst()
    }

    override suspend fun resetActionLimitUsage(
        actorUuid: String, action: LimitAction, period: LimitPeriod, periodStart: LocalDateTime,
        quoteCurrency: String, resetBy: String, now: LocalDateTime
    ) {
        repository.ensureActionLimitTotal(actorUuid, action.name, period.name, periodStart, quoteCurrency, now).awaitFirst()
        repository.closeActionLimitTotals(actorUuid, action.name, period.name, periodStart, resetBy, now).awaitFirst()
        repository.ensureActionLimitTotal(actorUuid, action.name, period.name, periodStart, quoteCurrency, now).awaitFirst()
    }

    override suspend fun releaseWithdrawalLimitUsage(operationId: String, now: LocalDateTime) {
        repository.findWithdrawalUsageKeys(operationId).collectList().awaitFirst().forEach { key ->
            repository.lockActionLimitUsage("action-limit:$key").awaitFirst()
        }
        repository.releaseWithdrawalLimitUsage(operationId, now).awaitFirst()
    }
}
