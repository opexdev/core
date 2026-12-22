package co.nilin.opex.api.ports.opex.controller

import co.nilin.opex.api.core.inout.*
import co.nilin.opex.api.core.inout.auth.TempOtpResponse
import co.nilin.opex.api.core.spi.AuthProxy
import co.nilin.opex.api.core.spi.WalletProxy
import co.nilin.opex.api.ports.opex.util.jwtAuthentication
import co.nilin.opex.api.ports.opex.util.tokenValue
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.Parameter
import io.swagger.v3.oas.annotations.enums.ParameterIn
import io.swagger.v3.oas.annotations.media.Content
import io.swagger.v3.oas.annotations.media.Schema
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.security.SecurityRequirement
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.security.core.annotation.CurrentSecurityContext
import org.springframework.security.core.context.SecurityContext
import org.springframework.web.bind.annotation.*

@RestController
@RequestMapping("/opex/v1/withdraw")
@Tag(name = "Withdraw", description = "Authenticated user withdraw and OTP operations.")
class WithdrawController(
    private val walletProxy: WalletProxy,
    private val authProxy: AuthProxy
) {

    @GetMapping("/recipient/{username}")
    @Operation(
        summary = "Look up a transfer recipient by eight-digit username",
        security = [SecurityRequirement(name = "bearerAuth")],
        parameters = [
            Parameter(
                name = "username",
                `in` = ParameterIn.PATH,
                required = true,
                description = "Eight-digit username, including any leading zeros.",
                example = "01234515",
                schema = Schema(type = "string")
            )
        ]
    )
    suspend fun findRecipient(
        @Parameter(hidden = true) @CurrentSecurityContext securityContext: SecurityContext,
        @PathVariable("username") username: String
    ): RecipientName = authProxy.findRecipient(
        securityContext.jwtAuthentication().tokenValue(), securityContext.authentication.name, username
    )

    @PostMapping("/internal-address")
    @Operation(summary = "Check if a destination address belongs to the platform, including unassigned addresses", security = [SecurityRequirement(name = "bearerAuth")])
    suspend fun isInternalAddress(
        @Parameter(hidden = true) @CurrentSecurityContext securityContext: SecurityContext,
        @RequestBody request: InternalAddressRequest
    ): Boolean = walletProxy.isInternalAddress(securityContext.jwtAuthentication().tokenValue(), request)

    @PostMapping
    @Operation(
        summary = "Request withdraw",
        description = """POST /opex/v1/withdraw.
Security: Bearer user-token required. Required authority: PERM_withdraw:crypto or PERM_withdraw:fiat.

For username transfers, use the OffChain INTERNAL gateway UUID and put the eight-digit username in destAddress.
For crypto withdrawals, put the memo/tag in destNote. Internal destinations settle with zero fee and return DONE after the last OTP.
Behavior: Verify every method in remainingMethods in any order. TOTP uses the authenticator without a request step.
Allowed values:
- otpType: SMS, EMAIL, TOTP.
- withdraw status: REQUESTED, CREATED, ACCEPTED, CANCELED, REJECTED, DONE.
- withdrawType:  ON_CHAIN, OFF_CHAIN.
- transferMethod: CARD, SHEBA, IPG, EXCHANGE, MANUALLY, VOUCHER, MPG, REWARD, INTERNAL.""",
        security = [SecurityRequirement(name = "bearerAuth")],
        responses = [
            ApiResponse(
                responseCode = "200",
                description = "Successful response.",
                content = [Content(
                    mediaType = "application/json",
                    schema = Schema(implementation = WithdrawActionResult::class)
                )]
            ),
            ApiResponse(
                responseCode = "401",
                description = "Unauthorized. Bearer token is missing, invalid, or expired. Error body: code 1003, or 5025 when the token is outdated.",
                content = [Content()]
            ),
            ApiResponse(
                responseCode = "403",
                description = "Forbidden. Required authority is missing: PERM_withdraw:crypto or PERM_withdraw:fiat. Error body: code 5027.",
                content = [Content()]
            )
        ]
    )
    suspend fun requestWithdraw(
        @Parameter(hidden = true)
        @CurrentSecurityContext securityContext: SecurityContext,
        @RequestBody request: RequestWithdrawBody
    ): WithdrawActionResult? {
        return walletProxy.requestWithdraw(
            securityContext.jwtAuthentication().tokenValue(),
            request
        )
    }

    @PutMapping("/{withdrawUuid}/cancel")
    @Operation(
        summary = "Cancel withdraw",
        description = """PUT /opex/v1/withdraw/{withdrawUuid}/cancel.
Security: Bearer user-token required. Required authority: PERM_withdraw:crypto or PERM_withdraw:fiat.
Allowed values:
- otpType: SMS, EMAIL, TOTP.
- withdraw status: REQUESTED, CREATED, ACCEPTED, CANCELED, REJECTED, DONE.
- withdrawType:  ON_CHAIN, OFF_CHAIN.
- transferMethod: CARD, SHEBA, IPG, EXCHANGE, MANUALLY, VOUCHER, MPG, REWARD, INTERNAL.""",
        security = [SecurityRequirement(name = "bearerAuth")],
        responses = [
            ApiResponse(responseCode = "200", description = "No response body.", content = [Content()]),
            ApiResponse(
                responseCode = "401",
                description = "Unauthorized. Bearer token is missing, invalid, or expired. Error body: code 1003, or 5025 when the token is outdated.",
                content = [Content()]
            ),
            ApiResponse(
                responseCode = "403",
                description = "Forbidden. Required authority is missing: PERM_withdraw:crypto or PERM_withdraw:fiat. Error body: code 5027.",
                content = [Content()]
            )
        ]
    )
    suspend fun cancelWithdraw(
        @Parameter(hidden = true)
        @CurrentSecurityContext securityContext: SecurityContext,
        @Parameter(name = "withdrawUuid", description = "Withdraw UUID.", required = true)
        @PathVariable withdrawUuid: String
    ) {
        walletProxy.cancelWithdraw(
            securityContext.jwtAuthentication().tokenValue(),
            withdrawUuid
        )
    }

    @GetMapping("/{withdrawUuid}")
    @Operation(
        summary = "Find withdraw",
        description = """GET /opex/v1/withdraw/{withdrawUuid}.
Security: Bearer user-token required. Requires authenticated user JWT.
Allowed values:
- otpType: SMS, EMAIL, TOTP.
- withdraw status: REQUESTED, CREATED, ACCEPTED, CANCELED, REJECTED, DONE.
- withdrawType:  ON_CHAIN, OFF_CHAIN.
- transferMethod: CARD, SHEBA, IPG, EXCHANGE, MANUALLY, VOUCHER, MPG, REWARD, INTERNAL.""",
        security = [SecurityRequirement(name = "bearerAuth")],
        responses = [
            ApiResponse(
                responseCode = "200",
                description = "Successful response.",
                content = [Content(
                    mediaType = "application/json",
                    schema = Schema(implementation = WithdrawResponse::class)
                )]
            ),
            ApiResponse(
                responseCode = "401",
                description = "Unauthorized. Bearer token is missing, invalid, or expired. Error body: code 1003, or 5025 when the token is outdated.",
                content = [Content()]
            )
        ]
    )
    suspend fun findWithdraw(
        @Parameter(hidden = true)
        @CurrentSecurityContext securityContext: SecurityContext,
        @Parameter(name = "withdrawUuid", description = "Withdraw UUID.", required = true)
        @PathVariable withdrawUuid: String
    ): WithdrawResponse {
        return walletProxy.findWithdraw(
            securityContext.jwtAuthentication().tokenValue(),
            withdrawUuid
        )
    }

    @PostMapping("/{withdrawUuid}/otp/{otpType}/request")
    @Operation(
        summary = "Request otp",
        description = """POST /opex/v1/withdraw/{withdrawUuid}/otp/{otpType}/request.
Validation: `otpType` allowed values: SMS, EMAIL, TOTP.
Security: Bearer user-token required. Required authority: PERM_withdraw:crypto or PERM_withdraw:fiat.

For TOTP this checks enrollment only. Error 12006 means setup is incomplete.
Allowed values:
- otpType: SMS, EMAIL, TOTP.
- withdraw status: REQUESTED, CREATED, ACCEPTED, CANCELED, REJECTED, DONE.
- withdrawType:  ON_CHAIN, OFF_CHAIN.
- transferMethod: CARD, SHEBA, IPG, EXCHANGE, MANUALLY, VOUCHER, MPG, REWARD, INTERNAL.""",
        security = [SecurityRequirement(name = "bearerAuth")],
        responses = [
            ApiResponse(
                responseCode = "200",
                description = "Successful response.",
                content = [Content(
                    mediaType = "application/json",
                    schema = Schema(implementation = TempOtpResponse::class)
                )]
            ),
            ApiResponse(
                responseCode = "401",
                description = "Unauthorized. Bearer token is missing, invalid, or expired. Error body: code 1003, or 5025 when the token is outdated.",
                content = [Content()]
            ),
            ApiResponse(
                responseCode = "403",
                description = "Forbidden. Required authority is missing: PERM_withdraw:crypto or PERM_withdraw:fiat. Error body: code 5027.",
                content = [Content()]
            )
        ]
    )
    suspend fun requestOTP(
        @Parameter(hidden = true)
        @CurrentSecurityContext securityContext: SecurityContext,
        @Parameter(name = "withdrawUuid", description = "Withdraw UUID.", required = true)
        @PathVariable withdrawUuid: String,
        @Parameter(name = "otpType", description = "Selected OTP method. Allowed values: SMS, EMAIL, TOTP.", required = true)
        @PathVariable otpType: OTPType
    ): TempOtpResponse {
        return walletProxy.requestWithdrawOTP(securityContext.jwtAuthentication().tokenValue(), withdrawUuid, otpType)
    }

    @PostMapping("/{withdrawUuid}/otp/{otpType}/verify")
    @Operation(
        summary = "Verify otp",
        description = """POST /opex/v1/withdraw/{withdrawUuid}/otp/{otpType}/verify.
Validation: `otpType` allowed values: SMS, EMAIL, TOTP. `otpCode` is required.
Security: Bearer user-token required. Required authority: PERM_withdraw:crypto or PERM_withdraw:fiat.

Validation: `otpType` must be a supported method selected for this withdrawal, including TOTP. `otpCode` is required for verification.
Allowed values:
- otpType: SMS, EMAIL, TOTP.
- withdraw status: REQUESTED, CREATED, ACCEPTED, CANCELED, REJECTED, DONE.
- withdrawType:  ON_CHAIN, OFF_CHAIN.
- transferMethod: CARD, SHEBA, IPG, EXCHANGE, MANUALLY, VOUCHER, MPG, REWARD, INTERNAL.""",
        security = [SecurityRequirement(name = "bearerAuth")],
        responses = [
            ApiResponse(
                responseCode = "200",
                description = "Successful response.",
                content = [Content(
                    mediaType = "application/json",
                    schema = Schema(implementation = WithdrawActionResult::class)
                )]
            ),
            ApiResponse(
                responseCode = "401",
                description = "Unauthorized. Bearer token is missing, invalid, or expired. Error body: code 1003, or 5025 when the token is outdated.",
                content = [Content()]
            ),
            ApiResponse(
                responseCode = "403",
                description = "Forbidden. Required authority is missing: PERM_withdraw:crypto or PERM_withdraw:fiat. Error body: code 5027.",
                content = [Content()]
            )
        ]
    )
    suspend fun verifyOTP(
        @Parameter(hidden = true)
        @CurrentSecurityContext securityContext: SecurityContext,
        @Parameter(name = "withdrawUuid", description = "Withdraw UUID.", required = true)
        @PathVariable withdrawUuid: String,
        @Parameter(name = "otpType", description = "OTP delivery type. Allowed values: SMS, EMAIL, TOTP.", required = true)
        @PathVariable otpType: OTPType,
        @Parameter(name = "otpCode", description = "OTP code received by user.", required = true)
        @RequestParam otpCode: String
    ): WithdrawActionResult {
        return walletProxy.verifyWithdrawOTP(
            securityContext.jwtAuthentication().tokenValue(),
            withdrawUuid,
            otpType,
            otpCode
        )
    }
}
