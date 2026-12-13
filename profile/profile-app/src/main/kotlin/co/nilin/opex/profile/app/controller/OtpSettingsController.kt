package co.nilin.opex.profile.app.controller

import co.nilin.opex.common.OpexError
import co.nilin.opex.profile.app.service.OtpSettingsService
import co.nilin.opex.profile.core.data.otp.*
import co.nilin.opex.profile.core.spi.OtpSettingsPersister
import org.springframework.security.core.annotation.CurrentSecurityContext
import org.springframework.security.core.context.SecurityContext
import org.springframework.web.bind.annotation.*

@RestController
@RequestMapping("/otp-settings")
class OtpSettingsController(private val service: OtpSettingsService) {
    @GetMapping
    suspend fun getWithdrawOtpSettings(@CurrentSecurityContext context: SecurityContext) =
        service.getWithdrawOtpSettings(context.authentication.name)

    @PostMapping("/withdraw/enable/request")
    suspend fun requestEnableWithdrawOtp(@CurrentSecurityContext context: SecurityContext, @RequestBody request: WithdrawOtpRequest) =
        service.requestWithdrawMethodChange(context.authentication.name, request.method, WithdrawOtpAction.ENABLE)

    @PostMapping("/withdraw/enable/confirm")
    suspend fun confirmEnableWithdrawOtp(@CurrentSecurityContext context: SecurityContext, @RequestBody request: ConfirmWithdrawOtp) =
        service.confirmWithdrawMethodChange(context.authentication.name, request, WithdrawOtpAction.ENABLE)

    @PostMapping("/withdraw/disable/request")
    suspend fun requestDisableWithdrawOtp(@CurrentSecurityContext context: SecurityContext, @RequestBody request: WithdrawOtpRequest) =
        service.requestWithdrawMethodChange(context.authentication.name, request.method, WithdrawOtpAction.DISABLE)

    @PostMapping("/withdraw/disable/confirm")
    suspend fun confirmDisableWithdrawOtp(@CurrentSecurityContext context: SecurityContext, @RequestBody request: ConfirmWithdrawOtp) =
        service.confirmWithdrawMethodChange(context.authentication.name, request, WithdrawOtpAction.DISABLE)
}

@RestController
@RequestMapping("/admin/profile/{userId}/otp-settings")
class AdminOtpSettingsController(private val service: OtpSettingsService) {
    @GetMapping
    suspend fun getUserOtpSettings(@PathVariable userId: String) = service.getOtpSettings(userId)

    @PutMapping("/withdraw")
    suspend fun updateUserWithdrawSettings(
        @PathVariable userId: String,
        @RequestBody request: AdminWithdrawOtpRequest,
        @CurrentSecurityContext context: SecurityContext
    ) = service.replaceWithdrawMethodsAsAdmin(context.authentication.name, userId, request)
}

@RestController
@RequestMapping("/internal/otp-settings/{userId}")
class InternalOtpSettingsController(private val settings: OtpSettingsPersister) {
    data class UpdateLogin(val login: LoginOtp, val version: Long)

    @GetMapping
    suspend fun getLoginSettings(@PathVariable userId: String) =
        settings.findLogin(userId) ?: throw OpexError.OTPConfigNotFound.exception()

    @PostMapping("/{login}")
    suspend fun initializeOtpSettings(
        @PathVariable userId: String, @PathVariable login: LoginOtp,
        @RequestParam(defaultValue = "false") legacy: Boolean
    ) = settings.initialize(userId, login, legacy)

    @PutMapping
    suspend fun updateLoginSettings(@PathVariable userId: String, @RequestBody body: UpdateLogin) {
        if (!settings.updateLogin(userId, body.login, body.version))
            throw OpexError.OTPSettingsConflict.exception()
    }
}
