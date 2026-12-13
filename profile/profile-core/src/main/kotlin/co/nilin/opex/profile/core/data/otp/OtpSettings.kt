package co.nilin.opex.profile.core.data.otp

enum class OtpMethod { SMS, EMAIL, TOTP }
enum class LoginOtp { NONE, SMS, EMAIL, TOTP }

data class LoginOtpSettings(val login: LoginOtp, val version: Long)

data class OtpSettings(
    val login: LoginOtp,
    val withdraw: Set<OtpMethod>,
    val version: Long
)

enum class WithdrawOtpAction { ENABLE, DISABLE }

data class AdminWithdrawOtpRequest(val methods: List<OtpMethod>)
data class WithdrawOtpRequest(val method: OtpMethod)
data class ConfirmWithdrawOtp(val method: OtpMethod, val otp: String)
data class TotpStatus(val isActivated: Boolean, val isEnabled: Boolean, val label: String? = null)
data class TotpVerification(val result: Boolean)
