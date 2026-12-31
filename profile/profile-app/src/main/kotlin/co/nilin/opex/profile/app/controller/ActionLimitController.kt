package co.nilin.opex.profile.app.controller

import co.nilin.opex.profile.app.service.ActionLimitService
import org.springframework.security.core.annotation.CurrentSecurityContext
import org.springframework.security.core.context.SecurityContext
import org.springframework.web.bind.annotation.*

@RestController
class ActionLimitController(private val actionLimitService: ActionLimitService) {

    @GetMapping("/action-limits")
    suspend fun getLimitUsage(
        @CurrentSecurityContext context: SecurityContext
    ) =
        actionLimitService.getMyActionLimitUsage(context.authentication)

}
