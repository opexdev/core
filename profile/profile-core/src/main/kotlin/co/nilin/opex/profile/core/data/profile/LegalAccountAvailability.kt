package co.nilin.opex.profile.core.data.profile

data class LegalAccountAvailability(
    val nationalCode: String,
    val email: String? = null,
    val mobile: String? = null,
    val companyRegistrationNumber: String,
    val companyNationalId: String
)
