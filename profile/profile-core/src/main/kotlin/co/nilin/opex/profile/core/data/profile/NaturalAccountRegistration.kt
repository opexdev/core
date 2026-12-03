package co.nilin.opex.profile.core.data.profile

data class NaturalAccountAvailability(
    val nationalCode: String,
    val email: String? = null,
    val mobile: String? = null
)

data class NaturalAccountRegistration(
    val uuid: String,
    val firstName: String,
    val lastName: String,
    val nationalCode: String,
    val email: String? = null,
    val mobile: String? = null,
    val nationality: NationalityType,
    val gender: Gender,
    val birthDate: Long,
    val address: String? = null,
    val telephone: String? = null,
    val postalCode: String? = null
)

data class NaturalAccountApproval(
    val mobileIdentityMatch: Boolean? = null,
    val personalIdentityMatch: Boolean? = null
)
