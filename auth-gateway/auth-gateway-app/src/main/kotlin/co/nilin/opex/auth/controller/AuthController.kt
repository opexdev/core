package co.nilin.opex.auth.controller

import co.nilin.opex.auth.model.*
import co.nilin.opex.auth.service.LoginService
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.Parameter
import io.swagger.v3.oas.annotations.media.Content
import io.swagger.v3.oas.annotations.media.Schema
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.security.SecurityRequirement
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.http.ResponseEntity
import org.springframework.http.server.reactive.ServerHttpRequest
import org.springframework.security.core.annotation.CurrentSecurityContext
import org.springframework.security.core.context.SecurityContext
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/v1/oauth/protocol/openid-connect/")
@Tag(
    name = "Auth Gateway - Token",
    description = "Token, OTP confirmation, external IdP token, and refresh-token operations."
)
class AuthController(private val loginService: LoginService) {

    @PostMapping("/token")
    @Operation(
        summary = "Request token",
        description = """POST /v1/oauth/protocol/openid-connect/token.
Security: Public endpoint. No Bearer token is required.

Behavior: Starts password-flow login. If OTP is required, the response contains OTP metadata instead of a final access token.
For email or SMS OTP, the response also contains a temporary `resendToken`.
Allowed values:
- captchaType: INTERNAL, ARCAPTCHA, HCAPTCHA.""",
        responses = [
            ApiResponse(
                responseCode = "200",
                description = "Successful response.",
                content = [Content(
                    mediaType = "application/json",
                    schema = Schema(implementation = TokenResponse::class)
                )]
            )
        ]
    )
    suspend fun requestGetToken(
        @RequestBody tokenRequest: PasswordFlowTokenRequest,
        request: ServerHttpRequest
    ): ResponseEntity<TokenResponse> {
        tokenRequest.ipAddress = tokenRequest.ipAddress ?: resolveClientIp(request)
        val tokenResponse = loginService.requestGetToken(tokenRequest)
        return ResponseEntity.ok().body(tokenResponse)
    }

    @PostMapping("/token/confirm")
    @Operation(
        summary = "Confirm token request",
        description = """POST /v1/oauth/protocol/openid-connect/token/confirm.
Security: Public endpoint. No Bearer token is required.

Validation: `otp` and the pre-auth `token` returned by the token request flow are required.
Behavior: Completes password-flow login after OTP verification.""",
        responses = [
            ApiResponse(
                responseCode = "200",
                description = "Successful response.",
                content = [Content(
                    mediaType = "application/json",
                    schema = Schema(implementation = TokenResponse::class)
                )]
            )
        ]
    )
    suspend fun confirmGetToken(
        @RequestBody tokenRequest: ConfirmPasswordFlowTokenRequest,
        request: ServerHttpRequest
    ): ResponseEntity<TokenResponse> {
        tokenRequest.ipAddress = tokenRequest.ipAddress ?: resolveClientIp(request)
        val tokenResponse = loginService.confirmGetToken(tokenRequest)
        return ResponseEntity.ok().body(tokenResponse)
    }

    @PostMapping("/token/resend-otp")
    @Operation(
        summary = "Resend login OTP",
        description = """POST /v1/oauth/protocol/openid-connect/token/resend-otp.
Security: Security: Bearer pre-auth token required.Public endpoint. Send `resendToken` from the initial login response in the request body.

Behavior: Resends the OTP for an in-progress login flow.
Source of values: Use the pre-auth token returned by the token request flow.""",
        security = [SecurityRequirement(name = "bearerAuth")],
        responses = [
            ApiResponse(
                responseCode = "200",
                description = "Successful response.",
                content = [Content(
                    mediaType = "application/json",
                    schema = Schema(implementation = ResendOtpResponse::class)
                )]
            ),
            ApiResponse(
                responseCode = "400",
                description = "Invalid request, CaptchaRequired, or OTPAlreadyRequested."
            ),
            ApiResponse(
                responseCode = "401",
                description = "Unauthorized. Bearer token is missing, invalid, or expired. Error body: code 1003, or 5025 when the token is outdated.",
                content = [Content()]
            )
        ]
    )
    suspend fun resendOtp(
        @RequestBody resendOtpRequest: ResendOtpRequest,
        @Parameter(hidden = true)
        @CurrentSecurityContext securityContext: SecurityContext,
    ): ResponseEntity<ResendOtpResponse> {
        val response = loginService.resendLoginOtp(resendOtpRequest, securityContext.authentication.name)
        return ResponseEntity.ok().body(response)
    }

    @PostMapping("/token-external")
    @Operation(
        summary = "Request token by external IdP",
        description = """POST /v1/oauth/protocol/openid-connect/token-external.
Security: Public endpoint. No Bearer token is required.

Behavior: Exchanges an external identity-provider token for an Opex token. OTP verification data may be required depending on the account state.""",
        responses = [
            ApiResponse(
                responseCode = "200",
                description = "Successful response.",
                content = [Content(
                    mediaType = "application/json",
                    schema = Schema(implementation = TokenResponse::class)
                )]
            )
        ]
    )
    suspend fun getToken(@RequestBody tokenRequest: ExternalIdpTokenRequest): ResponseEntity<TokenResponse> {
        val tokenResponse = loginService.getToken(tokenRequest)
        return ResponseEntity.ok().body(tokenResponse)
    }

    @PostMapping("/refresh")
    @Operation(
        summary = "Refresh token",
        description = """POST /v1/oauth/protocol/openid-connect/refresh.
Security: Public endpoint. No Bearer token is required.

Validation: `refreshToken` and `clientId` are required.
Behavior: Issues a new access token from a valid refresh token.""",
        responses = [
            ApiResponse(
                responseCode = "200",
                description = "Successful response.",
                content = [Content(
                    mediaType = "application/json",
                    schema = Schema(implementation = TokenResponse::class)
                )]
            )
        ]
    )
    suspend fun refreshToken(
        @RequestBody tokenRequest: RefreshTokenRequest,
        request: ServerHttpRequest
    ): ResponseEntity<TokenResponse> {
        tokenRequest.ipAddress = tokenRequest.ipAddress ?: resolveClientIp(request)
        val tokenResponse = loginService.refreshToken(tokenRequest)
        return ResponseEntity.ok().body(tokenResponse)
    }

    @PostMapping("/token/renew")
    @Operation(
        summary = "Renew an outdated token",
        description = """POST /v1/oauth/protocol/openid-connect/token/renew.
Security: Bearer token required: the outdated access token itself.

Behavior: when a request fails with error 5025 (TokenOutdated) because the user's access changed, call this with
the same token to get a new access token carrying the current permissions, then retry the request. The new token
expires at the same time as the old one and has no refresh token. Clients that hold a refresh token can call
/refresh instead. Fails with 5026 if the token is not outdated.""",
        security = [SecurityRequirement(name = "bearerAuth")],
        responses = [
            ApiResponse(
                responseCode = "200",
                description = "Successful response.",
                content = [Content(
                    mediaType = "application/json",
                    schema = Schema(implementation = TokenResponse::class)
                )]
            )
        ]
    )
    suspend fun renewToken(
        @RequestBody(required = false) renewRequest: RenewTokenRequest?,
        @Parameter(hidden = true)
        @CurrentSecurityContext securityContext: SecurityContext,
    ): ResponseEntity<TokenResponse> {
        val jwt = securityContext.authentication.principal as Jwt
        return ResponseEntity.ok().body(loginService.renewToken(jwt, renewRequest ?: RenewTokenRequest()))
    }

    private fun resolveClientIp(request: ServerHttpRequest): String? {
        val realIp = request.headers.getFirst("X-Real-IP")?.takeIf { it.isNotBlank() }
        if (realIp != null) {
            return realIp
        }
        val forwardedFor = request.headers.getFirst("X-Forwarded-For")
        if (!forwardedFor.isNullOrBlank()) {
            return forwardedFor.substringBefore(",").trim()
        }
        return request.remoteAddress?.address?.hostAddress
    }
}
