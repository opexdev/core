package co.nilin.opex.api.ports.opex.controller

import co.nilin.opex.api.core.inout.auth.OTPVerifyResponse
import co.nilin.opex.api.core.inout.WithdrawOtpResponse
import co.nilin.opex.api.core.inout.ConfirmWithdrawOtp
import co.nilin.opex.api.core.inout.WithdrawOtpRequest
import co.nilin.opex.api.core.inout.WithdrawOtpSettings
import co.nilin.opex.api.core.spi.ProfileProxy
import co.nilin.opex.api.ports.opex.util.jwtAuthentication
import co.nilin.opex.api.ports.opex.util.tokenValue
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.Parameter
import io.swagger.v3.oas.annotations.media.Content
import io.swagger.v3.oas.annotations.media.ExampleObject
import io.swagger.v3.oas.annotations.media.Schema
import io.swagger.v3.oas.annotations.parameters.RequestBody as SwaggerRequestBody
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.security.SecurityRequirement
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.http.ResponseEntity
import org.springframework.security.core.annotation.CurrentSecurityContext
import org.springframework.security.core.context.SecurityContext
import org.springframework.web.bind.annotation.*

@RestController
@RequestMapping("/opex/v1/user/otp-settings/withdraw")
@Tag(name = "Withdrawal OTP Settings", description = "Read and manage withdrawal OTP methods.")
@SecurityRequirement(name = "bearerAuth")
class WithdrawOtpSettingsController(private val profileProxy: ProfileProxy) {

    @GetMapping
    @Operation(
        summary = "Get withdrawal OTP settings",
        description = """GET /opex/v1/user/otp-settings/withdraw.
Security: Bearer token is required.

Withdrawals require all listed methods. New accounts start with no methods until level 2. Use minMethods and maxMethods when editing.""",
        responses = [
            ApiResponse(
                responseCode = "200",
                description = "Current withdrawal OTP settings.",
                content = [Content(
                    mediaType = "application/json",
                    schema = Schema(implementation = WithdrawOtpSettings::class),
                    examples = [ExampleObject(value = """{"withdraw":["SMS","EMAIL"],"minMethods":1,"maxMethods":2}""")]
                )]
            ),
            ApiResponse(responseCode = "401", description = "Missing, invalid or expired bearer token.", content = [Content()]),
            ApiResponse(responseCode = "404", description = "OTP settings not found (12001).", content = [Content()])
        ]
    )
    suspend fun getWithdrawOtpSettings(
        @Parameter(hidden = true) @CurrentSecurityContext securityContext: SecurityContext
    ): WithdrawOtpSettings {
        return profileProxy.getWithdrawOtpSettings(securityContext.jwtAuthentication().tokenValue())
    }

    @PostMapping("/enable/request")
    @Operation(
        summary = "Request activation of one withdrawal OTP method",
        description = """POST /opex/v1/user/otp-settings/withdraw/enable/request.
Security: Bearer token is required.

Choose one inactive method (SMS, EMAIL or TOTP). Respect the minMethods and maxMethods returned by GET.
SMS and EMAIL send one code. TOTP returns the authenticator label.
On error 12006, complete authenticator setup with purpose WITHDRAW and repeat the request.
Confirm the same method at /withdraw/enable/confirm. A new request replaces the pending change.""",
        requestBody = SwaggerRequestBody(
            required = true,
            content = [Content(
                mediaType = "application/json",
                schema = Schema(implementation = WithdrawOtpRequest::class),
                examples = [ExampleObject(value = """{"method":"TOTP"}""")]
            )]
        ),
        responses = [
            ApiResponse(
                responseCode = "200",
                description = "OTP receiver for the selected method.",
                content = [Content(
                    mediaType = "application/json",
                    schema = Schema(implementation = WithdrawOtpResponse::class),
                    examples = [ExampleObject(value = """{"otpReceiver":{"receiver":"Opex : username","type":"TOTP"}}""")]
                )]
            ),
            ApiResponse(responseCode = "400", description = "Already enabled (5003), incomplete TOTP setup (12006), method count outside limits (12011/12012) or missing mobile/email (12016/12017).", content = [Content()]),
            ApiResponse(responseCode = "401", description = "Missing, invalid or expired bearer token.", content = [Content()]),
            ApiResponse(responseCode = "409", description = "Settings changed (12015) or withdrawal methods not initialized (12018).", content = [Content()]),
            ApiResponse(responseCode = "404", description = "OTP settings not configured (12001).", content = [Content()])
        ]
    )
    suspend fun requestEnableWithdrawOtp(
        @RequestBody request: WithdrawOtpRequest,
        @Parameter(hidden = true) @CurrentSecurityContext securityContext: SecurityContext
    ): ResponseEntity<WithdrawOtpResponse> {
        val response = profileProxy.requestEnableWithdrawOtp(securityContext.jwtAuthentication().tokenValue(), request)
        return ResponseEntity.ok(response)
    }

    @PostMapping("/enable/confirm")
    @Operation(
        summary = "Confirm activation of one withdrawal OTP method",
        description = """POST /opex/v1/user/otp-settings/withdraw/enable/confirm.
Security: Bearer token is required.

Send the same method as /withdraw/enable/request and its OTP as a string, preserving leading zeros.
Only this withdrawal method changes. Read GET /opex/v1/user/otp-settings/withdraw to refresh the selection.""",
        requestBody = SwaggerRequestBody(
            required = true,
            content = [Content(
                mediaType = "application/json",
                schema = Schema(implementation = ConfirmWithdrawOtp::class),
                examples = [ExampleObject(value = """{"method":"TOTP","otp":"012345"}""")]
            )]
        ),
        responses = [
            ApiResponse(
                responseCode = "200",
                description = "OTP verified and withdrawal settings updated.",
                content = [Content(
                    mediaType = "application/json",
                    schema = Schema(implementation = OTPVerifyResponse::class),
                    examples = [ExampleObject(value = """{"result":true,"type":"VALID"}""")]
                )]
            ),
            ApiResponse(responseCode = "400", description = "Already enabled (5003), missing OTP (5006), expired OTP (5017), invalid TOTP (12005), method count outside limits (12011/12012) or missing mobile/email (12016/12017).", content = [Content()]),
            ApiResponse(responseCode = "401", description = "Missing, invalid or expired bearer token.", content = [Content()]),
            ApiResponse(responseCode = "403", description = "Invalid OTP (5005).", content = [Content()]),
            ApiResponse(responseCode = "409", description = "No matching request (12014), settings changed (12015) or withdrawal methods not initialized (12018).", content = [Content()]),
            ApiResponse(responseCode = "404", description = "OTP settings not configured (12001).", content = [Content()])
        ]
    )
    suspend fun confirmEnableWithdrawOtp(
        @RequestBody request: ConfirmWithdrawOtp,
        @Parameter(hidden = true) @CurrentSecurityContext securityContext: SecurityContext
    ): ResponseEntity<OTPVerifyResponse> {
        val response = profileProxy.confirmEnableWithdrawOtp(securityContext.jwtAuthentication().tokenValue(), request)
        return ResponseEntity.ok(response)
    }

    @PostMapping("/disable/request")
    @Operation(
        summary = "Request deactivation of one withdrawal OTP method",
        description = """POST /opex/v1/user/otp-settings/withdraw/disable/request.
Security: Bearer token is required.

Choose one active method (SMS, EMAIL or TOTP). Respect the minMethods and maxMethods returned by GET.
SMS and EMAIL send one code. TOTP returns the authenticator label.
Confirm the same method at /withdraw/disable/confirm. A new request replaces the pending change.""",
        requestBody = SwaggerRequestBody(
            required = true,
            content = [Content(
                mediaType = "application/json",
                schema = Schema(implementation = WithdrawOtpRequest::class),
                examples = [ExampleObject(value = """{"method":"EMAIL"}""")]
            )]
        ),
        responses = [
            ApiResponse(
                responseCode = "200",
                description = "OTP receiver for the selected method.",
                content = [Content(
                    mediaType = "application/json",
                    schema = Schema(implementation = WithdrawOtpResponse::class),
                    examples = [ExampleObject(value = """{"otpReceiver":{"receiver":"user@example.org","type":"EMAIL"}}""")]
                )]
            ),
            ApiResponse(responseCode = "400", description = "Method not enabled (12010), method count outside limits (12011/12012) or missing mobile/email (12016/12017).", content = [Content()]),
            ApiResponse(responseCode = "401", description = "Missing, invalid or expired bearer token.", content = [Content()]),
            ApiResponse(responseCode = "409", description = "Settings changed (12015) or withdrawal methods not initialized (12018).", content = [Content()]),
            ApiResponse(responseCode = "404", description = "OTP settings not configured (12001).", content = [Content()])
        ]
    )
    suspend fun requestDisableWithdrawOtp(
        @RequestBody request: WithdrawOtpRequest,
        @Parameter(hidden = true) @CurrentSecurityContext securityContext: SecurityContext
    ): ResponseEntity<WithdrawOtpResponse> {
        val response = profileProxy.requestDisableWithdrawOtp(securityContext.jwtAuthentication().tokenValue(), request)
        return ResponseEntity.ok(response)
    }

    @PostMapping("/disable/confirm")
    @Operation(
        summary = "Confirm deactivation of one withdrawal OTP method",
        description = """POST /opex/v1/user/otp-settings/withdraw/disable/confirm.
Security: Bearer token is required.

Send the same method as /withdraw/disable/request and its OTP as a string, preserving leading zeros.
Only this withdrawal method changes. Read GET /opex/v1/user/otp-settings/withdraw to refresh the selection.""",
        requestBody = SwaggerRequestBody(
            required = true,
            content = [Content(
                mediaType = "application/json",
                schema = Schema(implementation = ConfirmWithdrawOtp::class),
                examples = [ExampleObject(value = """{"method":"EMAIL","otp":"012345"}""")]
            )]
        ),
        responses = [
            ApiResponse(
                responseCode = "200",
                description = "OTP verified and withdrawal settings updated.",
                content = [Content(
                    mediaType = "application/json",
                    schema = Schema(implementation = OTPVerifyResponse::class),
                    examples = [ExampleObject(value = """{"result":true,"type":"VALID"}""")]
                )]
            ),
            ApiResponse(responseCode = "400", description = "Method not enabled (12010), missing OTP (5006), expired OTP (5017), invalid TOTP (12005), method count outside limits (12011/12012) or missing mobile/email (12016/12017).", content = [Content()]),
            ApiResponse(responseCode = "401", description = "Missing, invalid or expired bearer token.", content = [Content()]),
            ApiResponse(responseCode = "403", description = "Invalid OTP (5005).", content = [Content()]),
            ApiResponse(responseCode = "409", description = "No matching request (12014), settings changed (12015) or withdrawal methods not initialized (12018).", content = [Content()]),
            ApiResponse(responseCode = "404", description = "OTP settings not configured (12001).", content = [Content()])
        ]
    )
    suspend fun confirmDisableWithdrawOtp(
        @RequestBody request: ConfirmWithdrawOtp,
        @Parameter(hidden = true) @CurrentSecurityContext securityContext: SecurityContext
    ): ResponseEntity<OTPVerifyResponse> {
        val response = profileProxy.confirmDisableWithdrawOtp(securityContext.jwtAuthentication().tokenValue(), request)
        return ResponseEntity.ok(response)
    }
}
