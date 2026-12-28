package co.nilin.opex.api.ports.opex.controller

import co.nilin.opex.api.core.inout.ActionLimitRequest
import co.nilin.opex.api.core.inout.UpdateActionLimitStatusRequest
import co.nilin.opex.api.core.inout.ResetActionLimitUsageRequest
import org.springframework.http.HttpStatus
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
@RequestMapping("/opex/v1/admin/action-limits")
@Tag(name = "Admin Action Limits", description = "User and administrator action limits and usage")
class AdminActionLimitController(private val profileProxy: ProfileProxy) {

    @GetMapping("/actions")
    @Operation(
        summary = "List available actions",
        security = [SecurityRequirement(name = "bearerAuth")],
        responses = [
            ApiResponse(responseCode = "200", description = "Success"),
            ApiResponse(responseCode = "403", description = "Access denied")
        ]
    )
    suspend fun getLimitActions(
        @CurrentSecurityContext context: SecurityContext
    ) =
        profileProxy.getLimitActions(context.jwtAuthentication().tokenValue())

    @GetMapping("/user/{userId}")
    @Operation(
        summary = "Get action limits for a user",
        security = [SecurityRequirement(name = "bearerAuth")],
        responses = [
            ApiResponse(responseCode = "200", description = "Success"),
            ApiResponse(responseCode = "403", description = "Access denied")
        ]
    )
    suspend fun getUserActionLimits(
        @PathVariable userId: String,
        @CurrentSecurityContext context: SecurityContext
    ) =
        profileProxy.getUserActionLimits(context.jwtAuthentication().tokenValue(), userId)

    @GetMapping("/user/{userId}/usage")
    @Operation(
        summary = "Get current usage for a user",
        security = [SecurityRequirement(name = "bearerAuth")],
        responses = [
            ApiResponse(responseCode = "200", description = "Success"),
            ApiResponse(responseCode = "403", description = "Access denied")
        ]
    )
    suspend fun getUserActionLimitUsage(
        @PathVariable userId: String,
        @CurrentSecurityContext context: SecurityContext
    ) =
        profileProxy.getUserActionLimitUsage(context.jwtAuthentication().tokenValue(), userId)

    @GetMapping("/user/{userId}/history")
    @Operation(
        summary = "Get action limit history for a user",
        security = [SecurityRequirement(name = "bearerAuth")],
        responses = [
            ApiResponse(responseCode = "200", description = "Success"),
            ApiResponse(responseCode = "403", description = "Access denied")
        ]
    )
    suspend fun getUserActionLimitHistory(
        @PathVariable userId: String,
        @RequestParam(defaultValue = "0") offset: Int,
        @RequestParam(defaultValue = "100") size: Int,
        @CurrentSecurityContext context: SecurityContext
    ) =
        profileProxy.getUserActionLimitHistory(context.jwtAuthentication().tokenValue(), userId, offset, size)

    @PostMapping("/user/{userId}")
    @Operation(
        summary = "Create an action limit",
        security = [SecurityRequirement(name = "bearerAuth")],
        responses = [
            ApiResponse(responseCode = "200", description = "Success"),
            ApiResponse(responseCode = "403", description = "Access denied")
        ]
    )
    suspend fun createActionLimit(
        @PathVariable userId: String,
        @RequestBody request: ActionLimitRequest,
        @CurrentSecurityContext context: SecurityContext
    ) =
        profileProxy.createActionLimit(context.jwtAuthentication().tokenValue(), userId, request)

    @PutMapping("/user/{userId}/{id}")
    @Operation(
        summary = "Update an action limit",
        security = [SecurityRequirement(name = "bearerAuth")],
        responses = [
            ApiResponse(responseCode = "200", description = "Success"),
            ApiResponse(responseCode = "403", description = "Access denied")
        ]
    )
    suspend fun updateActionLimit(
        @PathVariable userId: String,
        @PathVariable id: Long,
        @RequestBody request: ActionLimitRequest,
        @CurrentSecurityContext context: SecurityContext
    ) =
        profileProxy.updateActionLimit(context.jwtAuthentication().tokenValue(), userId, id, request)

    @PatchMapping("/{id}/status")
    @Operation(
        summary = "Enable or disable an action limit",
        security = [SecurityRequirement(name = "bearerAuth")],
        responses = [
            ApiResponse(responseCode = "200", description = "Success"),
            ApiResponse(responseCode = "403", description = "Access denied")
        ]
    )
    suspend fun updateActionLimitStatus(
        @PathVariable id: Long,
        @RequestBody request: UpdateActionLimitStatusRequest,
        @CurrentSecurityContext context: SecurityContext
    ) =
        profileProxy.updateActionLimitStatus(context.jwtAuthentication().tokenValue(), id, request)

    @PostMapping("/user/{userId}/usage/reset")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    suspend fun resetActionLimitUsage(
        @PathVariable userId: String,
        @RequestBody request: ResetActionLimitUsageRequest,
        @CurrentSecurityContext context: SecurityContext
    ) = profileProxy.resetActionLimitUsage(context.jwtAuthentication().tokenValue(), userId, request)
}
