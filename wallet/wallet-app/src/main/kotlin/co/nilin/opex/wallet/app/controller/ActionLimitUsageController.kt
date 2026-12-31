package co.nilin.opex.wallet.app.controller

import co.nilin.opex.wallet.core.model.ActionLimitRule
import co.nilin.opex.wallet.core.model.LimitPeriod
import co.nilin.opex.wallet.core.model.LimitAction
import co.nilin.opex.wallet.core.inout.ResetActionLimitUsageRequest
import co.nilin.opex.wallet.core.service.ActionLimitService
import org.springframework.http.HttpStatus
import org.springframework.security.core.annotation.CurrentSecurityContext
import org.springframework.security.core.context.SecurityContext
import org.springframework.web.bind.annotation.*

@RestController
class ActionLimitUsageController(private val actionLimitService: ActionLimitService) {
    @GetMapping("/internal/action-limits/withdraw/volume")
    suspend fun getWithdrawVolume(@CurrentSecurityContext context: SecurityContext, @RequestParam period: LimitPeriod) =
        actionLimitService.getActionVolume(context.authentication.name, LimitAction.WITHDRAW, period)

    @GetMapping("/internal/action-limits/deposit/volume")
    suspend fun getDepositVolume(@CurrentSecurityContext context: SecurityContext, @RequestParam period: LimitPeriod) =
        actionLimitService.getActionVolume(context.authentication.name, LimitAction.DEPOSIT, period)

    @PostMapping("/internal/action-limits/{userUuid}/usage")
    suspend fun getActionLimitUsage(@PathVariable userUuid: String, @RequestBody rules: List<ActionLimitRule>) =
        actionLimitService.getActionLimitUsage(userUuid, rules)

    @PostMapping("/internal/action-limits/{userUuid}/usage/reset/{resetBy}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    suspend fun resetActionLimitUsage(@PathVariable userUuid: String, @PathVariable resetBy: String,
                                      @RequestBody request: ResetActionLimitUsageRequest) =
        actionLimitService.resetActionLimitUsage(userUuid, request.action, request.period, resetBy)

}
