package co.nilin.opex.api.ports.opex.service

import co.nilin.opex.api.core.inout.NaturalAccountAvailabilityRequest
import co.nilin.opex.api.core.inout.NaturalAccountRegistrationRequest
import co.nilin.opex.api.core.inout.NaturalAccountRegistrationResponse
import co.nilin.opex.api.core.inout.RegisterNaturalAccountRequest
import co.nilin.opex.api.core.inout.auth.ProvisionUserRequest
import co.nilin.opex.api.core.inout.auth.UserSecurityResponse
import co.nilin.opex.api.core.spi.AuthProxy
import co.nilin.opex.api.core.spi.ProfileProxy
import co.nilin.opex.common.OpexError
import co.nilin.opex.common.utils.LoggerDelegate
import org.springframework.stereotype.Service

@Service
class NaturalAccountRegistrationService(
    private val authProxy: AuthProxy,
    private val profileProxy: ProfileProxy
) {
    private val logger by LoggerDelegate()

    suspend fun register(token: String, request: NaturalAccountRegistrationRequest): NaturalAccountRegistrationResponse {
        val details = request.trimmed()
        validate(details)

        profileProxy.ensureNaturalAccountAvailable(
            token,
            NaturalAccountAvailabilityRequest(
                nationalCode = details.nationalCode,
                email = details.email,
                mobile = details.mobile
            )
        )

        val user = authProxy.createNaturalUser(
            ProvisionUserRequest(
                firstName = details.firstName,
                lastName = details.lastName,
                email = details.email,
                mobile = details.mobile,
                otpConfig = details.otpConfig,
                password = details.password,
                mustChangePassword = details.mustChangePassword
            ),
            token
        )

        val profile = try {
            profileProxy.registerNaturalAccount(
                token,
                RegisterNaturalAccountRequest(
                    uuid = user.uuid,
                    firstName = details.firstName,
                    lastName = details.lastName,
                    nationalCode = details.nationalCode,
                    email = details.email,
                    mobile = details.mobile,
                    nationality = details.nationality,
                    gender = details.gender,
                    birthDate = details.birthDate,
                    address = details.address,
                    telephone = details.telephone,
                    postalCode = details.postalCode
                )
            )
        } catch (e: Exception) {
            deleteUser(token, user.uuid)
            throw e
        }

        val passwordEmailSent = !user.passwordSet && authProxy.sendCredentials(user.uuid, token).emailSent

        return NaturalAccountRegistrationResponse(
            profile = profile,
            security = UserSecurityResponse(user.otpConfig, user.mustChangePassword),
            passwordEmailSent = passwordEmailSent
        )
    }

    private fun NaturalAccountRegistrationRequest.trimmed() = copy(
        firstName = firstName.trim(),
        lastName = lastName.trim(),
        nationalCode = nationalCode.trim(),
        email = email?.trim()?.ifEmpty { null },
        mobile = mobile?.trim()?.ifEmpty { null },
        address = address?.trim()?.ifEmpty { null },
        telephone = telephone?.trim()?.ifEmpty { null },
        postalCode = postalCode?.trim()?.ifEmpty { null }
    )

    private fun validate(request: NaturalAccountRegistrationRequest) {
        val missing = buildList {
            if (request.firstName.isBlank()) add("firstName")
            if (request.lastName.isBlank()) add("lastName")
            if (request.nationalCode.isBlank()) add("nationalCode")
        }
        if (missing.isNotEmpty())
            throw OpexError.InvalidRequestBody.exception("Missing required fields: ${missing.joinToString()}")
        if (request.email == null && request.mobile == null)
            throw OpexError.InvalidRequestBody.exception("At least one of email or mobile must be provided")
        if (request.birthDate <= 0 || request.birthDate > System.currentTimeMillis())
            throw OpexError.InvalidRequestBody.exception("birthDate must be a past epoch-millis timestamp")
    }

    private suspend fun deleteUser(token: String, uuid: String) {
        runCatching { authProxy.deleteUser(uuid, token) }
            .onFailure { logger.error("Could not roll back natural user $uuid", it) }
    }
}
