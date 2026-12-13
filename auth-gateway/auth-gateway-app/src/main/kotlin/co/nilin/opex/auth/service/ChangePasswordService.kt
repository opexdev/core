package co.nilin.opex.auth.service

import co.nilin.opex.auth.model.*
import co.nilin.opex.auth.proxy.KeycloakProxy
import co.nilin.opex.auth.proxy.OTPProxy
import co.nilin.opex.auth.proxy.ProfileOtpProxy
import co.nilin.opex.common.OpexError
import co.nilin.opex.common.utils.LoggerDelegate
import org.springframework.stereotype.Service

@Service
class ChangePasswordService(
    private val otpProxy: OTPProxy,
    private val settings: ProfileOtpProxy,
    private val keycloakProxy: KeycloakProxy,
    private val tempTokenService: TempTokenService
) {
    private val logger by LoggerDelegate()

    suspend fun requestChangePassword(request: ChangePasswordRequest, uuid: String): ChangePasswordResponse {
        if (request.newPassword.isBlank())
            throw OpexError.InvalidPassword.exception()

        val user = getUserByUuid(uuid)
        keycloakProxy.checkUserCredentials(user, request.currentPassword)

        val otpType = user.changePasswordOtpMethod()
        val token = tempTokenService.generateChangePasswordToken(user.id, otpType, request.newPassword)
        val (otp, otpCode) = sendOtp(user, otpType)

        return ChangePasswordResponse(token, otp, otpCode)
    }

    suspend fun forceChangePassword(request: ForceChangePasswordRequest) {
        if (request.newPassword.isBlank())
            throw OpexError.InvalidPassword.exception()

        val data = tempTokenService.verifyToken(request.token)
        if (!data.isValid || data.action != OTPAction.FORCE_CHANGE_PASSWORD)
            throw OpexError.InvalidToken.exception()

        val user = getUserByUuid(data.userId)
        if (!user.mustChangePassword)
            throw OpexError.PasswordChangeNotRequired.exception()

        keycloakProxy.resetPassword(user.id, request.newPassword)
        keycloakProxy.setMustChangePassword(user.id, false)
    }

    suspend fun resendChangePasswordOtp(request: ResendChangePasswordOtpRequest, uuid: String): ResendOtpResponse {
        val data = verifyToken(request.token, uuid)
        val user = getUserByUuid(uuid)
        val (otp, otpCode) = sendOtp(user, data.otpType)
        return ResendOtpResponse(otp, otpCode)
    }

    suspend fun confirmChangePassword(request: ConfirmChangePasswordRequest, uuid: String) {
        val data = verifyToken(request.token, uuid)
        val user = getUserByUuid(uuid)

        when (data.otpType) {
            OTPType.EMAIL, OTPType.SMS -> {
                val destination = user.getDestinationFor(data.otpType)
                val otpResult = otpProxy.verifyOTP(
                    OTPVerifyRequest(
                        userId = destination,
                        otpCodes = listOf(OTPCode(request.otp, data.otpType)),
                        action = OTPAction.CHANGE_PASSWORD.name,
                        receiver = destination
                    )
                )
                if (!otpResult.result) {
                    throw when (otpResult.type) {
                        OTPResultType.EXPIRED -> OpexError.ExpiredOTP.exception()
                        else -> OpexError.InvalidOTP.exception()
                    }
                }
            }

            OTPType.TOTP -> {
                val totpResult = otpProxy.verifyTOTP(userId = user.id, code = request.otp)
                if (!totpResult.result) throw OpexError.InvalidTOTPCode.exception()
            }

            OTPType.NONE -> throw OpexError.InvalidOTPType.exception()
        }

        keycloakProxy.resetPassword(user.id, data.newPassword)
        keycloakProxy.setMustChangePassword(user.id, false)
    }

    private fun verifyToken(token: String, uuid: String): ChangePasswordTokenData {
        val data = tempTokenService.verifyChangePasswordToken(token)
        if (!data.isValid) throw OpexError.InvalidToken.exception()
        if (data.userId != uuid) throw OpexError.UnAuthorized.exception()
        return data
    }

    private suspend fun sendOtp(user: KeycloakUser, otpType: OTPType): Pair<RequiredOTP, String?> {
        return when (otpType) {
            OTPType.EMAIL, OTPType.SMS -> {
                val destination = user.getDestinationFor(otpType)
                val res = otpProxy.requestOTP(
                    destination,
                    listOf(OTPReceiver(destination, otpType)),
                    OTPAction.CHANGE_PASSWORD
                )
                RequiredOTP(otpType, destination) to res.otp
            }

            OTPType.TOTP -> RequiredOTP(OTPType.TOTP, user.id) to null
            OTPType.NONE -> throw OpexError.InvalidOTPType.exception()
        }
    }

    private suspend fun getUserByUuid(uuid: String): KeycloakUser =
        keycloakProxy.findUserByUuid(uuid) ?: throw OpexError.UserNotFound.exception()

    // Uses the user's active 2FA method; falls back to EMAIL when 2FA is not enabled
    // (or to SMS when the user has no email)
    private suspend fun KeycloakUser.changePasswordOtpMethod(): OTPType {
        val current = settings.get(id).login
        return when {
            current != OTPType.NONE -> current
            !email.isNullOrBlank() -> OTPType.EMAIL
            !mobile.isNullOrBlank() -> OTPType.SMS
            else -> throw OpexError.BadRequest.exception()
        }
    }

    private fun KeycloakUser.getDestinationFor(method: OTPType): String = when (method) {
        OTPType.EMAIL -> email
        OTPType.SMS -> mobile
        else -> null
    } ?: throw OpexError.BadRequest.exception()
}
