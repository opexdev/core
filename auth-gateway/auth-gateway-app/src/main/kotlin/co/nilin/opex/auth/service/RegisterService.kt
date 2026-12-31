package co.nilin.opex.auth.service

import co.nilin.opex.auth.data.Device
import co.nilin.opex.auth.data.LoginEvent
import co.nilin.opex.auth.data.UserCreatedEvent
import co.nilin.opex.auth.data.UserRole
import co.nilin.opex.auth.kafka.AuthEventProducer
import co.nilin.opex.auth.model.*
import co.nilin.opex.auth.proxy.CaptchaProxy
import co.nilin.opex.auth.proxy.GoogleProxy
import co.nilin.opex.auth.proxy.KeycloakProxy
import co.nilin.opex.auth.proxy.OTPProxy
import co.nilin.opex.auth.proxy.ProfileOtpProxy
import co.nilin.opex.common.OpexError
import org.springframework.stereotype.Service
import java.time.LocalDateTime

@Service
class RegisterService(
    private val otpProxy: OTPProxy,
    private val settings: ProfileOtpProxy,
    private val keycloakProxy: KeycloakProxy,
    private val captchaProxy: CaptchaProxy,
    private val googleProxy: GoogleProxy,
    private val authProducer: AuthEventProducer,
    private val tempTokenService: TempTokenService,
    private val otpResendService: OtpResendService,

) {
    //TODO IMPORTANT: remove in production
    suspend fun registerUser(request: RegisterUserRequest): TempOtpResponse {
        val captchaAcceptedAt = captchaProxy.validateCaptcha(
            request.captchaCode,
            request.captchaType ?: CaptchaType.INTERNAL
        )
        val username = Username.create(request.username)
        val otpType = username.type.otpType
        val otpReceiver = OTPReceiver(request.username, otpType)
        val resendToken = otpResendService.issue(OTPAction.REGISTER, otpReceiver, captchaAcceptedAt)
        val res = otpProxy.requestOTP(request.username, listOf(otpReceiver), OTPAction.REGISTER)
        return TempOtpResponse(res.otp, otpReceiver, resendToken)
    }

    suspend fun resendRegistrationOtp(request: ResendOtpRequest): TempOtpResponse {
        val username = Username.create(request.username)
        val otpType = username.type.otpType
        val otpReceiver = OTPReceiver(request.username, otpType)
        return otpResendService.resend(OTPAction.REGISTER, otpReceiver, request.resendToken) {
            val res = otpProxy.requestOTP(request.username, listOf(otpReceiver), OTPAction.REGISTER)
            TempOtpResponse(res.otp, otpReceiver)
        }
    }

    suspend fun verifyRegister(request: VerifyOTPRequest): String {
        val username = Username.create(request.username)
        val userStatus = isUserDuplicate(username)
        val otpRequest = OTPVerifyRequest(
            username.value, listOf(OTPCode(request.otp, username.type.otpType)),
            action = OTPAction.REGISTER.name, receiver = username.value
        )
        val otpResult = otpProxy.verifyOTP(otpRequest)
        if (!otpResult.result) {
            when (otpResult.type) {
                OTPResultType.EXPIRED -> throw OpexError.ExpiredOTP.exception()
                else -> throw OpexError.InvalidOTP.exception()
            }
        }
        if (!userStatus)
            keycloakProxy.createUser(
                username,
                false
            )
        return tempTokenService.generateToken(username.value, OTPAction.REGISTER)
    }

    suspend fun confirmRegister(request: ConfirmRegisterRequest): Token? {
        val data = tempTokenService.verifyToken(request.token)
        if (!data.isValid || data.action != OTPAction.REGISTER)
            throw OpexError.InvalidRegisterToken.exception()

        val username = Username.create(data.userId)
        val user = keycloakProxy.findUserByUsername(username)
        if (user == null || user.enabled)
            throw OpexError.BadRequest.exception()

        settings.initialize(user.id, username.type.otpType)
        keycloakProxy.confirmCreateUser(user, request.password)
        keycloakProxy.assignRole(user.id, UserRole.LEVEL_1)

        // Send event to let other services know a user just registered
        val event = UserCreatedEvent(user.id, user.username, user.email, user.mobile, user.firstName, user.lastName , request.referralCode)
        authProducer.send(event)

        return if (request.clientId.isNullOrBlank() || request.clientSecret.isNullOrBlank())
            null
        else {
            val token = keycloakProxy.getUserToken(username, request.password, request.clientId, request.clientSecret)
            if (request.rememberMe == false)
                token.refreshToken = null
            sendLoginEvent(user.id, token.sessionState, request, token.expiresIn)
            return token
        }
    }

    suspend fun registerExternalIdpUser(externalIdpUserRegisterRequest: ExternalIdpUserRegisterRequest) {
        val decodedJWT = googleProxy.validateGoogleToken(externalIdpUserRegisterRequest.idToken)
        val email = decodedJWT.getClaim("email").asString()
            ?: throw OpexError.GmailNotFoundInToken.exception()
        val googleUserId = decodedJWT.getClaim("sub").asString()
            ?: throw OpexError.UserIDNotFoundInToken.exception()

        val username = Username.create(email) // Use email as the username

        val userId = keycloakProxy.createExternalIdpUser(email, username, externalIdpUserRegisterRequest.password)
        try {
            settings.initialize(userId, username.type.otpType)
            keycloakProxy.linkGoogleIdentity(userId, email, googleUserId)
        } catch (failure: Exception) {
            runCatching { keycloakProxy.deleteUser(userId) }.onFailure(failure::addSuppressed)
            throw failure
        }
    }

    private fun sendLoginEvent(
        userId: String,
        sessionState: String?,
        request: Device,
        expiresIn: Int
    ) {
        authProducer.send(
            LoginEvent(
                uuid = userId,
                deviceUuid = request.deviceUuid,
                appVersion = request.appVersion,
                osVersion = request.osVersion,
                pushToken = request.pushToken,
                os = request.os,
                brand = request.brand,
                model = request.model,
                platform = request.platform,
                agent = request.agent,
                buildNumber = request.buildNumber,
                ipAddress = request.ipAddress,
                sessionId = sessionState ?: "",
                expireDate = LocalDateTime.now().plusSeconds(expiresIn.toLong())
            )
        )
    }

    private suspend fun isUserDuplicate(username: Username): Boolean {
        val user = keycloakProxy.findUserByUsername(username)
        return if (user == null)
            false
        else if (!user.enabled)
            return true
        else
            throw OpexError.UserAlreadyExists.exception()
    }
}