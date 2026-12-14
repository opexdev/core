package co.nilin.opex.wallet.core.inout

import co.nilin.opex.wallet.core.inout.otp.OTPType
import co.nilin.opex.wallet.core.model.WithdrawStatus
import com.fasterxml.jackson.annotation.JsonInclude

@JsonInclude(JsonInclude.Include.NON_NULL)
class WithdrawActionResult(
    val withdrawId: String,
    val status: WithdrawStatus,
    val nextAction: WithdrawNextAction? = null,
    val remainingMethods: Set<OTPType>? = null
) {
    companion object {
        fun pending(id: String, remaining: Set<OTPType>): WithdrawActionResult {
            val next = when (remaining.first()) {
                OTPType.SMS -> WithdrawNextAction.OTP_MOBILE
                OTPType.EMAIL -> WithdrawNextAction.OTP_EMAIL
                OTPType.TOTP -> WithdrawNextAction.OTP_TOTP
            }
            return WithdrawActionResult(id, WithdrawStatus.REQUESTED, next, remaining)
        }
    }
}

enum class WithdrawNextAction {
    OTP_MOBILE, OTP_EMAIL, OTP_TOTP, WAITING_FOR_ADMIN
}
