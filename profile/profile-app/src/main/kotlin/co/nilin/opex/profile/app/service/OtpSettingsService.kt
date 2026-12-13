package co.nilin.opex.profile.app.service

import co.nilin.opex.common.OpexError
import co.nilin.opex.profile.core.data.otp.*
import co.nilin.opex.profile.core.data.profile.Profile
import co.nilin.opex.profile.core.spi.OtpProxy
import co.nilin.opex.profile.core.spi.OtpSettingsPersister
import co.nilin.opex.profile.core.spi.ProfilePersister
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Service
import java.util.UUID

@Service
class OtpSettingsService(
    private val settings: OtpSettingsPersister,
    private val profiles: ProfilePersister,
    private val otp: OtpProxy,
    @Value("\${app.otp.withdraw.defaults}") defaults: List<OtpMethod>,
    @Value("\${app.otp.withdraw.min}") private val minMethods: Int,
    @Value("\${app.otp.withdraw.max}") private val maxMethods: Int
) {
    private val logger = LoggerFactory.getLogger(javaClass)
    private val defaultMethods = defaults.toSet()

    init {
        require(minMethods in 1..maxMethods && maxMethods <= OtpMethod.values().size) {
            "Invalid withdrawal OTP limits"
        }
        require(defaults.size == defaultMethods.size && defaults.size in minMethods..maxMethods &&
            OtpMethod.TOTP !in defaults) { "Withdrawal defaults must be distinct SMS or EMAIL methods within the limits" }
    }

    suspend fun initializeDefaultWithdrawMethods(userId: String) = settings.initializeWithdrawMethods(userId, defaultMethods)

    data class WithdrawOtpSettingsResponse(
        val withdraw: Set<OtpMethod>,
        val minMethods: Int,
        val maxMethods: Int
    )

    suspend fun getWithdrawOtpSettings(userId: String): WithdrawOtpSettingsResponse {
        val current = loadOtpSettings(userId)
        return WithdrawOtpSettingsResponse(current.withdraw, minMethods, maxMethods)
    }

    data class OtpSettingsResponse(
        val login: LoginOtp,
        val withdraw: Set<OtpMethod>,
        val version: Long,
        val minMethods: Int,
        val maxMethods: Int
    )

    suspend fun getOtpSettings(userId: String): OtpSettingsResponse {
        val current = loadOtpSettings(userId)
        return OtpSettingsResponse(current.login, current.withdraw, current.version, minMethods, maxMethods)
    }

    private fun validateWithdrawMethods(methods: Collection<OtpMethod>): Set<OtpMethod> {
        val selected = methods.toSet()
        if (selected.size != methods.size) throw OpexError.DuplicateWithdrawOTPMethod.exception()
        if (selected.size < minMethods) throw OpexError.WithdrawOTPMinimumRequired.exception()
        if (selected.size > maxMethods) throw OpexError.WithdrawOTPMaximumExceeded.exception()
        return selected
    }

    suspend fun replaceWithdrawMethodsAsAdmin(adminId: String, userId: String, request: AdminWithdrawOtpRequest): OtpSettingsResponse {
        val current = loadOtpSettings(userId)
        val proposed = validateWithdrawMethods(request.methods)
        val profile = profiles.getProfile(userId)
        for (method in proposed) {
            if (method == OtpMethod.TOTP) requireActiveTotp(otp.totpStatus(userId)) else profile.otpReceiver(method)
        }
        if (!settings.updateWithdraw(userId, proposed, current.version))
            throw OpexError.OTPSettingsConflict.exception()
        logger.info("Admin {} updated withdrawal OTP methods for user {} to {}", adminId, userId, proposed)
        return getOtpSettings(userId)
    }

    private suspend fun loadOtpSettings(userId: String) =
        settings.find(userId) ?: throw OpexError.OTPConfigNotFound.exception()

    private fun resolveWithdrawMethods(current: OtpSettings, method: OtpMethod, action: WithdrawOtpAction): Set<OtpMethod> {
        if (current.withdraw.isEmpty()) throw OpexError.WithdrawOTPNotConfigured.exception()
        val proposed = when (action) {
            WithdrawOtpAction.ENABLE -> current.withdraw + method
            WithdrawOtpAction.DISABLE -> current.withdraw - method
        }
        if (proposed == current.withdraw) {
            if (action == WithdrawOtpAction.ENABLE) throw OpexError.OTPAlreadyEnabled.exception()
            throw OpexError.OTPMethodNotEnabled.exception()
        }
        return validateWithdrawMethods(proposed)
    }

    suspend fun requestWithdrawMethodChange(userId: String, method: OtpMethod, action: WithdrawOtpAction): TempOtpResponse {
        val current = loadOtpSettings(userId)
        val proposed = resolveWithdrawMethods(current, method, action)
        val id = UUID.randomUUID()
        val response = if (method == OtpMethod.TOTP) {
            val status = otp.totpStatus(userId)
            if (action == WithdrawOtpAction.ENABLE) requireActiveTotp(status)
            TempOtpResponse(null, status.label?.let { OTPReceiver(it, OTPType.TOTP) })
        } else {
            val receiver = profiles.getProfile(userId).otpReceiver(method)
            val sent = otp.requestOtp(NewOTPRequest(userId, listOf(receiver), "WITHDRAW_SETTINGS:$id"))
            TempOtpResponse(sent.otp, receiver)
        }
        if (!settings.savePendingWithdrawChange(userId, id, proposed, current.version)) throw OpexError.OTPSettingsConflict.exception()
        return response
    }

    suspend fun confirmWithdrawMethodChange(userId: String, request: ConfirmWithdrawOtp, action: WithdrawOtpAction): OTPVerifyResponse {
        if (request.otp.isBlank()) throw OpexError.OTPRequired.exception()
        val current = loadOtpSettings(userId)
        val proposed = resolveWithdrawMethods(current, request.method, action)
        val id = settings.findPendingWithdrawChangeId(userId, proposed, current.version)
            ?: throw OpexError.WithdrawOTPChangeNotFound.exception()
        val result = if (request.method == OtpMethod.TOTP) {
            if (!otp.verifyTotp(userId, request.otp)) throw OpexError.InvalidTOTPCode.exception()
            OTPVerifyResponse(true, OTPResultType.VALID)
        } else {
            val receiver = profiles.getProfile(userId).otpReceiver(request.method)
            otp.verifyOtp(
                VerifyOTPRequest(userId, listOf(OTPCode(receiver.type, request.otp)), "WITHDRAW_SETTINGS:$id", receiver.receiver)
            )
        }
        if (!result.result) {
            if (result.type == OTPResultType.EXPIRED) throw OpexError.ExpiredOTP.exception()
            throw OpexError.InvalidOTP.exception()
        }
        if (!settings.applyPendingWithdrawChange(userId, id, current.version)) throw OpexError.OTPSettingsConflict.exception()
        return result
    }

    private fun requireActiveTotp(status: TotpStatus) {
        if (!status.isEnabled || !status.isActivated) throw OpexError.TOTPSetupIncomplete.exception()
    }

    private fun Profile.otpReceiver(method: OtpMethod): OTPReceiver = when (method) {
        OtpMethod.TOTP -> throw OpexError.InvalidOTPType.exception()
        OtpMethod.SMS -> OTPReceiver(mobile?.takeIf { it.isNotBlank() }
            ?: throw OpexError.OTPMobileNotSet.exception(), OTPType.SMS)
        OtpMethod.EMAIL -> OTPReceiver(email?.takeIf { it.isNotBlank() }
            ?: throw OpexError.OTPEmailNotSet.exception(), OTPType.EMAIL)
    }
}
