package co.nilin.opex.api.core.inout

import co.nilin.opex.api.core.inout.auth.UserSecurityResponse


data class NaturalAccountRegistrationRequest(
    val firstName: String,
    val lastName: String,
    val nationalCode: String,
    val email: String? = null,
    val mobile: String? = null,
    val nationality: NationalityType,
    val gender: Gender,
    /** Epoch millis, the same format as the user's complete-profile request. */
    val birthDate: Long,
    val address: String? = null,
    val telephone: String? = null,
    val postalCode: String? = null,
    val otpConfig: OTPType? = null,
    val password: String? = null,
    val mustChangePassword: Boolean? = null
)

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

data class NaturalAccountRegistrationResponse(
    val profile: Profile,
    val security: UserSecurityResponse,
    val passwordEmailSent: Boolean
)

/**
 * Body of the admin endpoint that approves a natural account. Both inquiry results are optional,
 * because the admin may have run the inquiry by hand or not at all; a null one leaves the stored
 * value untouched.
 */
data class ApproveNaturalAccountRequest(
    val mobileIdentityMatch: Boolean? = null,
    val personalIdentityMatch: Boolean? = null
)
