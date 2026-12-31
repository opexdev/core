package co.nilin.opex.api.ports.opex.controller

import co.nilin.opex.api.core.inout.analytics.ActivityTotals
import co.nilin.opex.api.ports.opex.service.UserActivityAggregationService
import co.nilin.opex.api.ports.opex.util.jwtAuthentication
import co.nilin.opex.api.ports.opex.util.tokenValue
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.Parameter
import io.swagger.v3.oas.annotations.media.Content
import io.swagger.v3.oas.annotations.media.ExampleObject
import io.swagger.v3.oas.annotations.media.Schema
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.security.SecurityRequirement
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.security.core.annotation.CurrentSecurityContext
import org.springframework.security.core.context.SecurityContext
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/opex/v1/analytics")
@Tag(
    name = "User Analytics",
    description = "User activity analytics."
)
class UserAnalyticsController(
    private val userActivityAggregationService: UserActivityAggregationService
) {

    @GetMapping("/user-activity")
    @Operation(
        summary = "User activity",
        description = """GET /opex/v1/analytics/user-activity.
Security: Bearer user-token required. Requires authenticated user JWT.

Behavior:
- Returns activity totals for the last 31 days.
- Response object keys are epoch timestamps in milliseconds.
- All date/time values exposed by the API layer are timestamps.""",
        security = [SecurityRequirement(name = "bearerAuth")],
        responses = [
            ApiResponse(
                responseCode = "200",
                description = "Successful response. Map key is epoch timestamp in milliseconds. Map value is daily activity totals.",
                content = [Content(
                    mediaType = "application/json",
                    schema = Schema(type = "object", additionalPropertiesSchema = ActivityTotals::class),
                    examples = [ExampleObject(
                        name = "User activity response",
                        value = """
{
  "1715731200000": {
    "totalBalance": 1000.50,
    "totalWithdraw": 20.00,
    "totalDeposit": 200.00,
    "totalTrade": 150.00,
    "totalOrder": 3
  }
}
                        """
                    )]
                )]
            ),
            ApiResponse(
                responseCode = "401",
                description = "Unauthorized. Bearer token is missing, invalid, or expired. Error body: code 1003, or 5025 when the token is outdated.",
                content = [Content()]
            )
        ]
    )
    suspend fun userActivity(
        @Parameter(hidden = true)
        @CurrentSecurityContext securityContext: SecurityContext
    ): Map<Long, ActivityTotals> {
        val auth = securityContext.jwtAuthentication()
        return userActivityAggregationService.getLast31DaysUserStats(auth.tokenValue(), auth.name)
    }
}
