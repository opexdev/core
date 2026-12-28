package co.nilin.opex.profile.app.controller

import co.nilin.opex.profile.app.service.ActionLimitService
import co.nilin.opex.profile.core.data.limitation.ActionLimitRequest
import co.nilin.opex.profile.core.data.limitation.ResetActionLimitUsageRequest
import org.springframework.http.HttpStatus
import co.nilin.opex.profile.core.data.limitation.UpdateActionLimitStatusRequest
import org.springframework.security.core.annotation.CurrentSecurityContext
import org.springframework.security.core.context.SecurityContext
import org.springframework.web.bind.annotation.*

@RestController
class AdminActionLimitController(private val actionLimitService: ActionLimitService) {

    @GetMapping("/admin/action-limits/actions")
    fun getLimitActions(
        @CurrentSecurityContext context: SecurityContext
    ) =
        actionLimitService.getLimitActions(context.authentication)

    @GetMapping("/admin/action-limits/user/{userId}")
    suspend fun getUserActionLimits(
        @PathVariable userId: String,
        @CurrentSecurityContext context: SecurityContext
    ) =
        actionLimitService.getUserActionLimits(userId, context.authentication)

    @GetMapping("/admin/action-limits/user/{userId}/history")
    suspend fun getUserActionLimitHistory(
        @PathVariable userId: String,
        @RequestParam offset: Int,
        @RequestParam size: Int,
        @CurrentSecurityContext context: SecurityContext
    ) =
        actionLimitService.getUserActionLimitHistory(userId, context.authentication, offset, size)

    @PostMapping("/admin/action-limits/user/{userId}")
    suspend fun createActionLimit(
        @PathVariable userId: String,
        @RequestBody request: ActionLimitRequest,
        @CurrentSecurityContext context: SecurityContext
    ) =
        actionLimitService.saveActionLimit(userId, context.authentication, request)

    @PutMapping("/admin/action-limits/user/{userId}/{id}")
    suspend fun updateActionLimit(
        @PathVariable userId: String,
        @PathVariable id: Long,
        @RequestBody request: ActionLimitRequest,
        @CurrentSecurityContext context: SecurityContext
    ) =
        actionLimitService.saveActionLimit(userId, context.authentication, request, id)

    @PatchMapping("/admin/action-limits/{id}/status")
    suspend fun updateActionLimitStatus(
        @PathVariable id: Long,
        @RequestBody request: UpdateActionLimitStatusRequest,
        @CurrentSecurityContext context: SecurityContext
    ) =
        actionLimitService.updateActionLimitStatus(id, context.authentication, request.enabled)

    @GetMapping("/admin/action-limits/user/{userId}/usage")
    suspend fun getUserActionLimitUsage(
        @PathVariable userId: String,
        @CurrentSecurityContext context: SecurityContext
    ) =
        actionLimitService.getUserActionLimitUsage(userId, context.authentication)

    @PostMapping("/admin/action-limits/user/{userId}/usage/reset")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    suspend fun resetActionLimitUsage(
        @PathVariable userId: String,
        @RequestBody request: ResetActionLimitUsageRequest,
        @CurrentSecurityContext context: SecurityContext
    ) = actionLimitService.resetActionLimitUsage(userId, context.authentication, request)
}
