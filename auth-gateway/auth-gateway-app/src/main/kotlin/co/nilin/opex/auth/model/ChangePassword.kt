package co.nilin.opex.auth.model

data class ChangePasswordRequest(
    val currentPassword: String,
    val newPassword: String,
)

data class ForceChangePasswordRequest(
    val token: String,
    val newPassword: String,
)

data class ChangePasswordResponse(
    val token: String,
    val otpReceiver: RequiredOTP,
    val otpCode: String?,
)

data class ConfirmChangePasswordRequest(
    val token: String,
    val otp: String,
)

data class ResendChangePasswordOtpRequest(
    val token: String,
)

data class ChangePasswordTokenData(
    val isValid: Boolean,
    val userId: String,
    val otpType: OTPType,
    val newPassword: String,
)
