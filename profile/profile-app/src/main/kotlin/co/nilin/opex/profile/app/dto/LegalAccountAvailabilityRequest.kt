package co.nilin.opex.profile.app.dto

data class LegalAccountAvailabilityRequest(
    val nationalCode: String,
    val email: String? = null,
    val mobile: String? = null,
    val companyRegistrationNumber: String,
    val companyNationalId: String
)
