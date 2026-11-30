package co.nilin.opex.auth.model


data class ProvisionUserRequest(
    val firstName: String,
    val lastName: String,
    val email: String? = null,
    val mobile: String? = null,
    val otpConfig: OTPType? = null,
    val password: String? = null,
    val mustChangePassword: Boolean? = null
)

data class ProvisionUserResponse(
    val uuid: String,
    val otpConfig: OTPType,
    val mustChangePassword: Boolean,
    val passwordSet: Boolean
)

data class SetPasswordRequest(
    val password: String,
    val mustChangePassword: Boolean? = null
)

data class SendCredentialsResponse(val emailSent: Boolean)

data class UpdateUserSecurityRequest(
    val otpConfig: OTPType? = null,
    val mustChangePassword: Boolean? = null
)

/** The user is identified by the path or by the enclosing response, so it carries no uuid. */
data class UserSecurityResponse(
    val otpConfig: OTPType,
    val mustChangePassword: Boolean
)
