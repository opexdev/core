package co.nilin.opex.api.ports.opex.controller

import co.nilin.opex.api.core.spi.ProfileProxy
import co.nilin.opex.api.ports.opex.util.jwtAuthentication
import co.nilin.opex.api.ports.opex.util.tokenValue
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.security.SecurityRequirement
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.security.core.annotation.CurrentSecurityContext
import org.springframework.security.core.context.SecurityContext
import org.springframework.web.bind.annotation.*

@RestController
@RequestMapping("/opex/v1/action-limits")
@Tag(name = "Action Limits", description = "Current user action limit usage")
class ActionLimitController(private val profileProxy: ProfileProxy) {

    @GetMapping
    @Operation(
        summary = "Get my current action limit usage",
        security = [SecurityRequirement(name = "bearerAuth")],
        responses = [
            ApiResponse(responseCode = "200", description = "Success"),
            ApiResponse(responseCode = "403", description = "Access denied")
        ]
    )
    suspend fun getLimitUsage(
        @CurrentSecurityContext context: SecurityContext
    ) =
        profileProxy.getMyActionLimitUsage(context.jwtAuthentication().tokenValue())
}
