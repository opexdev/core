package co.nilin.opex.profile.core.spi

import co.nilin.opex.profile.core.data.otp.TotpStatus
import co.nilin.opex.profile.core.data.otp.NewOTPRequest
import co.nilin.opex.profile.core.data.otp.OTPVerifyResponse
import co.nilin.opex.profile.core.data.otp.TempOtpResponse
import co.nilin.opex.profile.core.data.otp.VerifyOTPRequest

interface OtpProxy {
    suspend fun verifyTotp(userId: String, code: String): Boolean
    suspend fun totpStatus(userId: String): TotpStatus
    suspend fun requestOtp(newOTPRequest: NewOTPRequest) : TempOtpResponse
    suspend fun verifyOtp(verifyOTPRequest: VerifyOTPRequest) : OTPVerifyResponse
}