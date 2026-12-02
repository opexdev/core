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

data class SendCredentialsResponse(val emailSent: Boolean)

data class UpdateUserSecurityRequest(
    val otpConfig: OTPType? = null,
    val mustChangePassword: Boolean? = null
)

data class UserSecurityResponse(
    val otpConfig: OTPType,
    val mustChangePassword: Boolean
)
