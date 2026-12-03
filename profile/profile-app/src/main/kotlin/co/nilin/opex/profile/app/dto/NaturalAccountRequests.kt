package co.nilin.opex.profile.app.dto

import co.nilin.opex.profile.core.data.profile.Gender
import co.nilin.opex.profile.core.data.profile.NationalityType

data class NaturalAccountAvailabilityRequest(
    val nationalCode: String,
    val email: String? = null,
    val mobile: String? = null
)

data class RegisterNaturalAccountRequest(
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

data class ApproveNaturalAccountRequest(
    val mobileIdentityMatch: Boolean? = null,
    val personalIdentityMatch: Boolean? = null
)
