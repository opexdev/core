package co.nilin.opex.auth.service

import co.nilin.opex.auth.data.PersonType
import co.nilin.opex.auth.data.UserCreatedEvent
import co.nilin.opex.auth.kafka.AuthEventProducer
import co.nilin.opex.auth.model.Attributes
import co.nilin.opex.auth.model.KeycloakUser
import co.nilin.opex.auth.model.OTPType
import co.nilin.opex.auth.model.ProvisionUserRequest
import co.nilin.opex.auth.model.ProvisionUserResponse
import co.nilin.opex.auth.model.SendCredentialsResponse
import co.nilin.opex.auth.model.SetPasswordRequest
import co.nilin.opex.auth.model.UpdateUserSecurityRequest
import co.nilin.opex.auth.model.UserSecurityResponse
import co.nilin.opex.auth.proxy.KeycloakProxy
import co.nilin.opex.auth.proxy.OTPProxy
import co.nilin.opex.common.OpexError
import co.nilin.opex.common.utils.LoggerDelegate
import org.springframework.beans.factory.annotation.Value
import org.springframework.core.io.ClassPathResource
import org.springframework.stereotype.Service
import org.springframework.web.reactive.function.client.WebClientResponseException
import java.security.SecureRandom

@Service
class AdminUserService(
    private val keycloakProxy: KeycloakProxy,
    private val authProducer: AuthEventProducer,
    private val emailSender: EmailSender,
    private val otpProxy: OTPProxy,
    @Value("\${app.name}")
    private val appName: String
) {
    private val logger by LoggerDelegate()

    private val template: String by lazy {
        ClassPathResource("templates/credentials-email-fa.html").inputStream
            .bufferedReader(Charsets.UTF_8)
            .use { it.readText() }
    }

    suspend fun createLegalRepresentative(request: ProvisionUserRequest, adminId: String): ProvisionUserResponse {
        return provisionUser(request, PersonType.LEGAL, adminId)
    }

    suspend fun createNaturalUser(request: ProvisionUserRequest, adminId: String): ProvisionUserResponse {
        return provisionUser(request, PersonType.NATURAL, adminId)
    }

    suspend fun sendCredentials(uuid: String, adminId: String): SendCredentialsResponse {
        val email = findUser(uuid).email
            ?: throw OpexError.BadRequest.exception("User has no email address")

        val password = generatePassword()
        keycloakProxy.setMustChangePassword(uuid, true)
        keycloakProxy.resetPassword(uuid, password)

        val body = template
            .replace("{{PASSWORD}}", password)
            .replace("{{APP_NAME}}", appName)
        val emailSent = emailSender.send(email, "$appName account credentials", body)
        if (!emailSent) logger.error("Could not deliver credentials email of $uuid")

        logger.info("Admin {} reset credentials of user {} (emailSent={})", adminId, uuid, emailSent)
        return SendCredentialsResponse(emailSent)
    }

    suspend fun setPassword(uuid: String, request: SetPasswordRequest, adminId: String) {
        if (request.password.isBlank()) throw OpexError.InvalidPassword.exception()

        val mustChangePassword = request.mustChangePassword ?: false
        findUser(uuid)
        keycloakProxy.setMustChangePassword(uuid, mustChangePassword)
        keycloakProxy.resetPassword(uuid, request.password)

        logger.info(
            "Admin {} set the password of user {} (mustChangePassword={})",
            adminId, uuid, mustChangePassword
        )
    }

    suspend fun getUserSecurity(uuid: String): UserSecurityResponse {
        return findUser(uuid).toSecurityResponse()
    }

    suspend fun updateUserSecurity(
        uuid: String,
        request: UpdateUserSecurityRequest,
        adminId: String
    ): UserSecurityResponse {
        if (request.otpConfig == null && request.mustChangePassword == null)
            throw OpexError.InvalidRequestBody.exception("At least one of otpConfig or mustChangePassword must be provided")

        val user = findUser(uuid)
        request.otpConfig?.let { validateOtpConfig(user, it) }

        keycloakProxy.updateSecurityAttributes(uuid, request.otpConfig, request.mustChangePassword)

        logger.info(
            "Admin {} updated security of user {} (otpConfig={}, mustChangePassword={})",
            adminId, uuid, request.otpConfig, request.mustChangePassword
        )
        return findUser(uuid).toSecurityResponse()
    }

    suspend fun deleteUser(uuid: String, adminId: String) {
        keycloakProxy.deleteUser(uuid)
        logger.info("Admin {} deleted user {}", adminId, uuid)
    }

    private suspend fun provisionUser(
        request: ProvisionUserRequest,
        personType: PersonType,
        adminId: String
    ): ProvisionUserResponse {
        val email = request.email?.trim()?.ifEmpty { null }
        val mobile = request.mobile?.trim()?.ifEmpty { null }
        validate(request.firstName, request.lastName, email, mobile)

        val otpConfig = resolveOtpConfig(request.otpConfig, email, mobile)
        val password = request.password?.takeIf { it.isNotBlank() }
        if (password == null && email == null) throw OpexError.InvalidRequestBody.exception(
            "An account without an email address needs a password, there is nowhere to send a generated one"
        )
        val mustChangePassword = resolveMustChangePassword(request.mustChangePassword, password)

        val uuid = keycloakProxy.createProvisionedUser(
            firstName = request.firstName,
            lastName = request.lastName,
            email = email,
            mobile = mobile,
            otpConfig = otpConfig,
            mustChangePassword = mustChangePassword,
            password = password
        )

        authProducer.send(
            UserCreatedEvent(
                uuid = uuid,
                username = email ?: mobile!!,
                email = email,
                mobile = mobile,
                firstName = request.firstName,
                lastName = request.lastName,
                personType = personType
            )
        )

        logger.info(
            "Admin {} created {} user {} (otpConfig={}, passwordSet={}, mustChangePassword={})",
            adminId, personType, uuid, otpConfig, password != null, mustChangePassword
        )
        return ProvisionUserResponse(uuid, otpConfig, mustChangePassword, passwordSet = password != null)
    }


    private fun resolveOtpConfig(requested: OTPType?, email: String?, mobile: String?): OTPType {
        val otpConfig = requested ?: if (mobile != null) OTPType.SMS else OTPType.EMAIL
        when (otpConfig) {
            // TOTP cannot be chosen here: the user has no authenticator registered yet
            OTPType.TOTP ->
                throw OpexError.InvalidOTPType.exception("TOTP can only be enabled after the user has set it up")

            OTPType.SMS -> if (mobile == null)
                throw OpexError.InvalidOTPType.exception("SMS OTP needs a mobile number")

            OTPType.EMAIL -> if (email == null)
                throw OpexError.InvalidOTPType.exception("Email OTP needs an email address")

            OTPType.NONE -> Unit
        }
        return otpConfig
    }


    private fun resolveMustChangePassword(requested: Boolean?, password: String?): Boolean {
        if (password != null) return requested ?: false

        if (requested == false) throw OpexError.InvalidRequestBody.exception(
            "A generated password is emailed to the user and always has to be changed"
        )
        return true
    }

    private fun validate(firstName: String, lastName: String, email: String?, mobile: String?) {
        val missing = buildList {
            if (firstName.isBlank()) add("firstName")
            if (lastName.isBlank()) add("lastName")
        }
        if (missing.isNotEmpty())
            throw OpexError.InvalidRequestBody.exception("Missing required fields: ${missing.joinToString()}")
        if (email == null && mobile == null)
            throw OpexError.InvalidRequestBody.exception("At least one of email or mobile must be provided")
    }


    private suspend fun validateOtpConfig(user: KeycloakUser, otpConfig: OTPType) {
        when (otpConfig) {
            OTPType.SMS -> if (user.mobile.isNullOrBlank())
                throw OpexError.BadRequest.exception("User has no mobile number for SMS OTP")

            OTPType.EMAIL -> if (user.email.isNullOrBlank())
                throw OpexError.BadRequest.exception("User has no email address for email OTP")

            OTPType.TOTP -> {
                // The otp service answers 404 for a user who never started a TOTP setup
                val totp = try {
                    otpProxy.queryTOTP(user.id)
                } catch (e: WebClientResponseException.NotFound) {
                    null
                }
                if (totp == null || !totp.isEnabled || !totp.isActivated)
                    throw OpexError.TOTPSetupIncomplete.exception()
            }

            OTPType.NONE -> Unit
        }
    }

    private suspend fun findUser(uuid: String): KeycloakUser =
        keycloakProxy.findUserByUuid(uuid) ?: throw OpexError.UserNotFound.exception()

    private fun KeycloakUser.toSecurityResponse() = UserSecurityResponse(
        otpConfig = attributes?.get(Attributes.OTP)?.firstOrNull()
            ?.let { runCatching { OTPType.valueOf(it) }.getOrNull() }
            ?: OTPType.NONE,
        mustChangePassword = mustChangePassword
    )

    private fun generatePassword(): String {
        val random = SecureRandom()
        val groups = listOf(
            ('A'..'Z').toList(),
            ('a'..'z').toList(),
            ('0'..'9').toList(),
            listOf('!', '@', '#', '$', '%')
        )
        val characters = groups.map { it[random.nextInt(it.size)] }.toMutableList()
        val alphabet = groups.flatten()
        repeat(PASSWORD_LENGTH - characters.size) {
            characters += alphabet[random.nextInt(alphabet.size)]
        }
        java.util.Collections.shuffle(characters, random)
        return characters.joinToString("")
    }

    private companion object {
        const val PASSWORD_LENGTH = 10
    }
}
