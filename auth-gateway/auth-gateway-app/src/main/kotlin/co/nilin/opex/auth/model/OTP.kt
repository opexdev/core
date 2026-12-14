package co.nilin.opex.auth.model

import jakarta.validation.constraints.NotBlank

data class OTPReceiver(
    val receiver: String,
    val type: OTPType,
)

data class OTPCode(
    @field:NotBlank(message = "code is required")
    val code: String,

    @field:NotBlank(message = "otpType is required")
    val otpType: OTPType,
)

data class OTPVerifyRequest(
    val userId: String,
    val otpCodes: List<OTPCode>,
    val action: String? = null,
    val receiver: String? = null
)

data class OTPVerifyResponse(
    val result: Boolean,
    val type: OTPResultType
)

data class TempOtpResponse(
    val otp: String?,
    val otpReceiver: OTPReceiver?,
    val resendToken: String? = null,
)

enum class OTPAction {
    REGISTER, LOGIN, FORGET, NONE, TWO_FACTOR, CHANGE_PASSWORD, FORCE_CHANGE_PASSWORD
}

enum class OTPResultType {
    VALID, EXPIRED, INCORRECT, INVALID
}
