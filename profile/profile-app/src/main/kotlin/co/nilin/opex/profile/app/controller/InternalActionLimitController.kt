package co.nilin.opex.profile.app.controller

import co.nilin.opex.profile.app.service.ActionLimitService
import co.nilin.opex.profile.core.data.limitation.LimitAction
import org.springframework.security.core.Authentication
import org.springframework.security.core.annotation.CurrentSecurityContext
import org.springframework.web.bind.annotation.*

@RestController
class InternalActionLimitController(private val actionLimitService: ActionLimitService) {

    @GetMapping("/internal/action-limits/withdraw/defaults")
    suspend fun getWithdrawLimitConfigs(
        @CurrentSecurityContext(expression = "authentication") actor: Authentication?
    ) = actionLimitService.getVolumeLimitConfigs(LimitAction.WITHDRAW, actor)

    @GetMapping("/internal/action-limits/deposit/defaults")
    suspend fun getDepositLimitConfigs(
        @CurrentSecurityContext(expression = "authentication") actor: Authentication?
    ) = actionLimitService.getVolumeLimitConfigs(LimitAction.DEPOSIT, actor)

    @GetMapping("/internal/action-limits/{userId}/{action}")
    suspend fun getEffectiveActionLimits(
        @PathVariable userId: String,
        @PathVariable action: LimitAction,
        @RequestParam(required = false) userLevel: String?
    ) =
        actionLimitService.getEffectiveActionLimits(userId, action, userLevel)
}
