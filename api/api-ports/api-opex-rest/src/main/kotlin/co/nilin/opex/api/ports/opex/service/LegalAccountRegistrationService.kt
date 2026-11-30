package co.nilin.opex.api.ports.opex.service

import co.nilin.opex.api.core.inout.LegalAccountAvailabilityRequest
import co.nilin.opex.api.core.inout.LegalAccountRegistrationResponse
import co.nilin.opex.api.core.inout.OTPType
import co.nilin.opex.api.core.inout.RegisterLegalAccountRequest
import co.nilin.opex.api.core.inout.auth.ProvisionUserRequest
import co.nilin.opex.api.core.spi.AuthProxy
import co.nilin.opex.api.core.spi.ProfileProxy
import co.nilin.opex.common.OpexError
import co.nilin.opex.common.utils.LoggerDelegate
import java.util.UUID
import org.springframework.stereotype.Service

@Service
class LegalAccountRegistrationService(
    private val documentStorage: CompanyDocumentStorage,
    private val authProxy: AuthProxy,
    private val profileProxy: ProfileProxy
) {
    private val logger by LoggerDelegate()

    data class LegalAccountDetails(
        val firstName: String,
        val lastName: String,
        val nationalCode: String,
        val email: String?,
        val mobile: String?,
        val companyName: String,
        val companyRegistrationNumber: String,
        val companyNationalId: String,
        val otpConfig: OTPType? = null,
        val password: String? = null,
        val mustChangePassword: Boolean? = null
    )

    suspend fun register(
        token: String,
        request: LegalAccountDetails,
        documents: CompanyDocumentStorage.CompanyDocuments
    ): LegalAccountRegistrationResponse {
        val companyUuid = UUID.randomUUID()
        val details = request.trimmed()
        validate(details)

        profileProxy.ensureLegalAccountAvailable(
            token,
            LegalAccountAvailabilityRequest(
                nationalCode = details.nationalCode,
                email = details.email,
                mobile = details.mobile,
                companyRegistrationNumber = details.companyRegistrationNumber,
                companyNationalId = details.companyNationalId
            )
        )

        val prepared = documentStorage.prepare(documents)
        val uploaded = documentStorage.upload(
            token, companyUuid, CompanyDocumentStorage.INITIAL_VERSION, prepared
        )

        // The auth gateway owns the otpConfig and password rules and reports what it applied
        val user = try {
            authProxy.createLegalRepresentative(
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
        } catch (e: Exception) {
            documentStorage.delete(token, uploaded.allKeys)
            throw e
        }

        val company = try {
            profileProxy.registerLegalAccount(
                token,
                RegisterLegalAccountRequest(
                    companyUuid = companyUuid,
                    uuid = user.uuid,
                    firstName = details.firstName,
                    lastName = details.lastName,
                    nationalCode = details.nationalCode,
                    email = details.email,
                    mobile = details.mobile,
                    companyName = details.companyName,
                    companyRegistrationNumber = details.companyRegistrationNumber,
                    companyNationalId = details.companyNationalId,
                    representativeNationalCardKey = uploaded.representativeNationalCardKey,
                    introductionLetterKey = uploaded.introductionLetterKey,
                    articlesOfAssociationKey = uploaded.articlesOfAssociationKey,
                    officialNewspaperKey = uploaded.officialNewspaperKey,
                    boardMemberDocumentKeys = uploaded.boardMemberDocumentKeys ?: emptyList()
                )
            )
        } catch (e: Exception) {
            deleteUser(token, user.uuid)
            documentStorage.delete(token, uploaded.allKeys)
            throw e
        }

        val passwordEmailSent = !user.passwordSet && authProxy.sendCredentials(user.uuid, token).emailSent

        return LegalAccountRegistrationResponse(user.uuid, company, passwordEmailSent)
    }

    private fun LegalAccountDetails.trimmed() = copy(
        firstName = firstName.trim(),
        lastName = lastName.trim(),
        nationalCode = nationalCode.trim(),
        email = email?.trim()?.ifEmpty { null },
        mobile = mobile?.trim()?.ifEmpty { null },
        companyName = companyName.trim(),
        companyRegistrationNumber = companyRegistrationNumber.trim(),
        companyNationalId = companyNationalId.trim()
    )

    private fun validate(details: LegalAccountDetails) {
        val missing = buildList {
            if (details.firstName.isBlank()) add("firstName")
            if (details.lastName.isBlank()) add("lastName")
            if (details.nationalCode.isBlank()) add("nationalCode")
            if (details.companyName.isBlank()) add("companyName")
            if (details.companyRegistrationNumber.isBlank()) add("companyRegistrationNumber")
            if (details.companyNationalId.isBlank()) add("companyNationalId")
        }
        if (missing.isNotEmpty())
            throw OpexError.InvalidRequestBody.exception("Missing required fields: ${missing.joinToString()}")
        if (details.email == null && details.mobile == null)
            throw OpexError.InvalidRequestBody.exception("At least one of email or mobile must be provided")
    }

    private suspend fun deleteUser(token: String, uuid: String) {
        runCatching { authProxy.deleteUser(uuid, token) }
            .onFailure { logger.error("Could not roll back representative $uuid", it) }
    }
}
