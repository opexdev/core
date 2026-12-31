package co.nilin.opex.wallet.core.service

import co.nilin.opex.common.OpexError
import co.nilin.opex.utility.error.data.OpexException
import co.nilin.opex.wallet.core.inout.ActionLimitCommand
import co.nilin.opex.wallet.core.inout.ActionLimitUsageResponse
import co.nilin.opex.wallet.core.model.*
import co.nilin.opex.wallet.core.spi.ActionLimitPriceProvider
import co.nilin.opex.wallet.core.spi.ActionLimitUsagePersister
import co.nilin.opex.wallet.core.spi.ProfileProxy
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.math.BigDecimal
import java.time.LocalDateTime
import java.time.ZoneId

@Service
class ActionLimitService(
    private val profileProxy: ProfileProxy,
    private val actionLimitUsagePersister: ActionLimitUsagePersister,
    private val actionLimitPriceProvider: ActionLimitPriceProvider,
    @Value("\${app.action-limit.time-zone:Asia/Tehran}") timeZone: String,
    @Value("\${app.withdraw-volume-calculation-currency}") private val quoteCurrency: String,
    private val actionLimitCalendar: ActionLimitCalendar
) {
    private val zone = ZoneId.of(timeZone)

    suspend fun validateActionLimit(request: ActionLimitCommand) = evaluateActionLimits(request, null)

    @Transactional
    suspend fun consumeActionLimit(
        request: ActionLimitCommand,
        operationId: String
    ) {
        evaluateActionLimits(request, operationId)
    }

    @Transactional
    suspend fun validateIncomingDeposit(
        request: ActionLimitCommand,
        operationId: String
    ): DepositStatus {
        require(request.action == LimitAction.DEPOSIT)
        return try {
            evaluateActionLimits(request, operationId)
            DepositStatus.DONE
        } catch (e: OpexException) {
            when (e.error) {
                OpexError.DepositLimitExceeded -> DepositStatus.INVALID
                else -> throw e
            }
        }
    }

    private suspend fun evaluateActionLimits(
        request: ActionLimitCommand,
        operationId: String?
    ) {
        val rules = profileProxy.getEffectiveActionLimits(request.actorUuid, request.action, request.userLevel).filter {
            it.action == request.action
        }
        if (operationId == null && rules.isEmpty()) return
        if (operationId != null) {
            actionLimitUsagePersister.lockActionLimitUsage(request.actorUuid, request.action)
            if (actionLimitUsagePersister.hasActionLimitUsage(request.actorUuid, request.action, operationId)) return
        }

        val rate = getConversionRate(request.currency)
        val now = LocalDateTime.now(zone)
        for (rule in rules) {
            if (rule.valueCurrency != quoteCurrency) missingRate()
            val cost = request.amount * (rate ?: missingRate())
            val remaining = getActionLimitUsage(request.actorUuid, rule, now).remaining ?: missingRate()
            if (cost > remaining) throw limitError(rule).exception()
        }
        if (operationId != null) {
            actionLimitUsagePersister.saveActionLimitUsage(request, operationId, quoteCurrency, rate, now)
        }
    }

    private suspend fun getConversionRate(currency: String): BigDecimal? =
        if (currency == quoteCurrency) BigDecimal.ONE
        else actionLimitPriceProvider.getConversionRate(currency, quoteCurrency)?.takeIf { it.signum() > 0 }

    private fun limitError(rule: ActionLimitRule) = when {
        rule.action == LimitAction.DEPOSIT -> OpexError.DepositLimitExceeded
        rule.action == LimitAction.ADMIN_MANUAL_DEPOSIT -> OpexError.DepositLimitExceeded
        rule.action == LimitAction.WITHDRAW && rule.period == LimitPeriod.DAY -> OpexError.WithdrawAmountExceeds
        else -> OpexError.InvalidMaximumAmount
    }

    private fun missingRate(): Nothing = throw OpexError.PriceNotFound.exception()

    suspend fun getActionLimitUsage(actorUuid: String, rules: List<ActionLimitRule>): List<ActionLimitUsageResponse> {
        val now = LocalDateTime.now(zone)
        return rules.map { getActionLimitUsage(actorUuid, it, now) }
    }

    suspend fun getActionVolume(actorUuid: String, action: LimitAction, period: LimitPeriod): BigDecimal {
        val since = actionLimitCalendar.getPeriodStart(period, LocalDateTime.now(zone))
        val summary = actionLimitUsagePersister.getActionLimitUsageSummary(actorUuid, action, period, since, quoteCurrency)
        if (summary.missingRate) missingRate()
        return summary.used
    }

    private suspend fun getActionLimitUsage(actorUuid: String, rule: ActionLimitRule, now: LocalDateTime): ActionLimitUsageResponse {
        val since = actionLimitCalendar.getPeriodStart(rule.period, now)
        val summary = actionLimitUsagePersister.getActionLimitUsageSummary(actorUuid, rule.action, rule.period, since,
            rule.valueCurrency)
        if (summary.missingRate) return ActionLimitUsageResponse(rule, null, null)
        val remaining = (rule.value - summary.used).max(BigDecimal.ZERO)
        return ActionLimitUsageResponse(rule, summary.used, remaining)
    }

    suspend fun deleteExpiredActionLimitUsage() =
        actionLimitUsagePersister.deleteActionLimitUsageBefore(LocalDateTime.now(zone).minusDays(32))

    @Transactional
    suspend fun resetActionLimitUsage(actorUuid: String, action: LimitAction, period: LimitPeriod, resetBy: String) {
        actionLimitUsagePersister.lockActionLimitUsage(actorUuid, action)
        val now = LocalDateTime.now(zone)
        actionLimitUsagePersister.resetActionLimitUsage(actorUuid, action, period,
            actionLimitCalendar.getPeriodStart(period, now), quoteCurrency, resetBy, now)
    }

    @Transactional
    suspend fun releaseWithdrawalLimitUsage(operationId: String) =
        actionLimitUsagePersister.releaseWithdrawalLimitUsage(operationId, LocalDateTime.now(zone))
}
