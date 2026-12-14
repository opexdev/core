package co.nilin.opex.api.core.inout

class WithdrawActionResult(
    val withdrawId: String, val status: WithdrawStatus, val nextAction: WithdrawNextAction? = null,
    val remainingMethods: Set<OTPType>? = null
)

enum class WithdrawNextAction() {
    OTP_MOBILE,
    OTP_EMAIL,
    OTP_TOTP,
    WAITING_FOR_ADMIN;
}