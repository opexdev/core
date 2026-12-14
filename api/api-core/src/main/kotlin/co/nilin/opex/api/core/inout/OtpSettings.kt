package co.nilin.opex.api.core.inout

import com.fasterxml.jackson.annotation.JsonInclude

enum class WithdrawOtpMethod { SMS, EMAIL, TOTP }

data class OtpSettings(
    val login: OTPType,
    val withdraw: Set<WithdrawOtpMethod>,
    val version: Long,
    val minMethods: Int,
    val maxMethods: Int
)

data class WithdrawOtpSettings(
    val withdraw: Set<WithdrawOtpMethod>,
    val minMethods: Int,
    val maxMethods: Int
)

data class AdminWithdrawOtpRequest(val methods: List<WithdrawOtpMethod>)
data class WithdrawOtpRequest(val method: WithdrawOtpMethod)
data class ConfirmWithdrawOtp(val method: WithdrawOtpMethod, val otp: String)

@JsonInclude(JsonInclude.Include.NON_NULL)
data class WithdrawOtpResponse(val otp: String?, val otpReceiver: OTPReceiver?)
