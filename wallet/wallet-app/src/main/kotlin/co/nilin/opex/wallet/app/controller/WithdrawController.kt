package co.nilin.opex.wallet.app.controller

import co.nilin.opex.common.security.Permissions
import co.nilin.opex.common.OpexError
import co.nilin.opex.common.security.jwtAuthentication
import co.nilin.opex.common.security.tokenValue
import co.nilin.opex.wallet.app.dto.RequestWithdrawBody
import co.nilin.opex.wallet.app.dto.WithdrawHistoryRequest
import co.nilin.opex.wallet.app.utils.asLocalDateTime
import co.nilin.opex.wallet.core.inout.InternalAddressRequest
import co.nilin.opex.wallet.core.inout.RecipientName
import co.nilin.opex.wallet.core.inout.TransactionSummary
import co.nilin.opex.wallet.core.inout.WithdrawActionResult
import co.nilin.opex.wallet.core.inout.WithdrawCommand
import co.nilin.opex.wallet.core.inout.WithdrawResponse
import co.nilin.opex.wallet.core.inout.otp.OTPType
import co.nilin.opex.wallet.core.inout.otp.TempOtpResponse
import co.nilin.opex.wallet.core.service.WithdrawService
import org.springframework.core.env.Environment
import org.springframework.core.env.Profiles
import org.springframework.security.core.annotation.CurrentSecurityContext
import org.springframework.security.core.context.SecurityContext
import org.springframework.web.bind.annotation.*
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

@RestController
@RequestMapping("/withdraw")
class WithdrawController(private val withdrawService: WithdrawService, environment: Environment) {

    // otc tokens carry no permissions claim; its SecurityConfig authorizes withdraws by role and level
    private val checkPermissions = !environment.acceptsProfiles(Profiles.of("otc"))

    private fun SecurityContext.permissions(): Set<String>? =
        if (checkPermissions)
            authentication.authorities
                .mapNotNull { it.authority }
                .filter { it.startsWith(Permissions.AUTHORITY_PREFIX) }
                .map { it.removePrefix(Permissions.AUTHORITY_PREFIX) }
                .toSet()
        else null

    @GetMapping("/recipient/{username}")
    suspend fun findRecipient(
        @CurrentSecurityContext securityContext: SecurityContext,
        @PathVariable username: String
    ): RecipientName = withdrawService.findRecipient(
        securityContext.jwtAuthentication().tokenValue(), securityContext.authentication.name, username
    )

    @PostMapping("/internal-address")
    suspend fun isInternalAddress(
        @CurrentSecurityContext securityContext: SecurityContext,
        @RequestBody request: InternalAddressRequest
    ): Boolean = withdrawService.isInternalAddress(
        securityContext.jwtAuthentication().tokenValue(), securityContext.authentication.name, request
    )

    @GetMapping("/{withdrawUuid}")
    suspend fun findWithdraw(@PathVariable withdrawUuid: String): WithdrawResponse {
        return withdrawService.findWithdraw(withdrawUuid) ?: throw OpexError.WithdrawNotFound.exception()
    }

    @PostMapping
    suspend fun requestWithdraw(
        @CurrentSecurityContext securityContext: SecurityContext,
        @RequestBody request: RequestWithdrawBody
    ): WithdrawActionResult {
        return withdrawService.requestWithdraw(
            with(request) {
                WithdrawCommand(
                    securityContext.authentication.name,
                    currency,
                    amount,
                    destSymbol,
                    destAddress,
                    destNetwork,
                    destNote,
                    gatewayUuid,
                    null,
                    null
                )
            },
            securityContext.jwtAuthentication().tokenValue(),
            securityContext.permissions()
        )
    }

    @PostMapping("/{withdrawId}/otp/{otpType}/request")
    suspend fun requestOTP(
        @CurrentSecurityContext securityContext: SecurityContext,
        @PathVariable withdrawId: String,
        @PathVariable otpType: OTPType
    ): TempOtpResponse {
        return withdrawService.requestOTP(
            securityContext.jwtAuthentication().tokenValue(),
            securityContext.authentication.name,
            withdrawId,
            otpType,
            securityContext.permissions()
        )
    }

    @PostMapping("/{withdrawId}/otp/{otpType}/verify")
    suspend fun verifyOTP(
        @CurrentSecurityContext securityContext: SecurityContext,
        @PathVariable withdrawId: String,
        @PathVariable otpType: OTPType,
        @RequestParam otpCode: String,
    ): WithdrawActionResult {
        return withdrawService.verifyOTP(
            securityContext.jwtAuthentication().tokenValue(),
            securityContext.authentication.name,
            withdrawId,
            otpType,
            otpCode,
            securityContext.permissions()
        )
    }

    @PostMapping("/{withdrawId}/cancel")
    suspend fun cancelWithdraw(
        @CurrentSecurityContext securityContext: SecurityContext,
        @PathVariable withdrawId: String
    ) {
        withdrawService.cancelWithdraw(securityContext.authentication.name, withdrawId, securityContext.permissions())
    }

    @PostMapping("/history")
    suspend fun getWithdrawTransactionsForUser(
        @CurrentSecurityContext securityContext: SecurityContext,
        @RequestBody request: WithdrawHistoryRequest,
    ): List<WithdrawResponse> {
        return withdrawService.findWithdrawHistory(
            securityContext.authentication.name,
            request.currency,
            request.startTime?.let {
                LocalDateTime.ofInstant(Instant.ofEpochMilli(request.startTime), ZoneId.systemDefault())
            },
            request.endTime?.let {
                LocalDateTime.ofInstant(Instant.ofEpochMilli(request.endTime), ZoneId.systemDefault())
            },
            request.limit!!,
            request.offset!!,
            request.ascendingByTime,
            request.status
        ).map {
            WithdrawResponse(
                it.withdrawId,
                it.uuid,
                it.amount,
                it.currency,
                it.appliedFee,
                it.destAmount,
                it.destSymbol,
                it.destAddress,
                it.destNetwork,
                it.destNote,
                it.destTransactionRef,
                it.statusReason,
                it.status,
                it.applicator,
                it.withdrawType,
                it.attachment,
                it.createDate,
                it.lastUpdateDate,
                it.transferMethod,
                it.otpRequired
            )
        }
    }

    @PostMapping("/history/count")
    suspend fun getWithdrawTransactionsCountForUser(
        @CurrentSecurityContext securityContext: SecurityContext,
        @RequestBody request: WithdrawHistoryRequest,
    ): Long {
        return withdrawService.findWithdrawHistoryCount(
            securityContext.authentication.name,
            request.currency,
            request.startTime?.let {
                LocalDateTime.ofInstant(Instant.ofEpochMilli(request.startTime), ZoneId.systemDefault())
            },
            request.endTime?.let {
                LocalDateTime.ofInstant(Instant.ofEpochMilli(request.endTime), ZoneId.systemDefault())
            },
            request.status
        )
    }

    @GetMapping("/summary/{uuid}")
    suspend fun getUserWithdrawSummary(
        @RequestParam startTime: Long?,
        @RequestParam endTime: Long?,
        @RequestParam limit: Int?,
        @PathVariable uuid: String,
    ): List<TransactionSummary> {
        return withdrawService.getWithdrawSummary(
            uuid,
            startTime?.asLocalDateTime(),
            endTime?.asLocalDateTime(),
            limit,
        )
    }


}



