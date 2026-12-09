package co.nilin.opex.api.app.controller

import co.nilin.opex.api.core.spi.RateLimitConfigService
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.media.Content
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.security.SecurityRequirement
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/v1/rate-limit")
@Tag(
    name = "API App - Rate Limit",
    description = "Rate-limit administration operations."
)
class RateLimitController(
    private val rateLimitConfig: RateLimitConfigService,
) {

    @GetMapping
    @Operation(
        summary = "Reload rate-limit config",
        description = """GET /v1/rate-limit.
Security: Bearer admin-token required. Required authority: PERM_admin_api_key:write.

Behavior: Reloads rate-limit configuration from the configured source.
Response body: No response body.""",
        security = [SecurityRequirement(name = "bearerAuth")],
        responses = [
            ApiResponse(responseCode = "200", description = "Successful response. No response body.", content = [Content()]),
            ApiResponse(responseCode = "401", description = "Unauthorized. Bearer token is missing, invalid, or expired. Error body: code 1003, or 5025 when the token is outdated.", content = [Content()]),
            ApiResponse(responseCode = "403", description = "Forbidden. Required admin permission is missing. Error body: code 5027.", content = [Content()])
        ]
    )
    suspend fun reloadRateLimits() {
        rateLimitConfig.loadConfig()
    }
}
