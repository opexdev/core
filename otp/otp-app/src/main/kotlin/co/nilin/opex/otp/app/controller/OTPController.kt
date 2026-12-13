package co.nilin.opex.otp.app.controller

import co.nilin.opex.common.OpexError
import co.nilin.opex.otp.app.data.NewOTPRequest
import co.nilin.opex.otp.app.data.OTPResult
import co.nilin.opex.otp.app.data.VerifyOTPRequest
import co.nilin.opex.otp.app.model.OTPType
import co.nilin.opex.otp.app.service.OTPService
import org.springframework.beans.factory.annotation.Value
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/v1/otp")
class OTPController(
    private val otpService: OTPService,
    @Value("\${otp.response-enabled}") private val otpCodeResponseEnabled: Boolean,
) {

    //TODO IMPORTANT: remove in production
    data class TempOtpResponse(val otp: String?)
    //TODO IMPORTANT: remove in production

    //TODO IMPORTANT: remove in production
    @PostMapping
    suspend fun requestOTP(@RequestBody request: NewOTPRequest): ResponseEntity<TempOtpResponse> {
        validateOTPRequest(request.receivers.map { it.type })
        val code = if (request.receivers.size == 1)
            otpService.requestOTP(
                request.receivers[0].receiver,
                request.receivers[0].type,
                request.userId,
                request.action
            )
        else
            otpService.requestCompositeOTP(request.receivers.toSet(), request.userId, request.action)
        val tempOtpResponse = if (otpCodeResponseEnabled) code else null
        return ResponseEntity.status(HttpStatus.CREATED).body(TempOtpResponse(tempOtpResponse))
    }

    @PostMapping("/verify")
    suspend fun verifyOTP(@RequestBody request: VerifyOTPRequest): OTPResult {
        validateOTPRequest(request.otpCodes.map { it.type })
        val result = if (request.otpCodes.size == 1)
            otpService.verifyOTP(request.otpCodes[0].code, request.userId, request.otpCodes[0].type, request.action, request.receiver)
        else
            otpService.verifyCompositeOTP(request.otpCodes.toSet(), request.userId)
        return result
    }

    private fun validateOTPRequest(request: List<OTPType>) {
        if (request.isEmpty() || request.contains(OTPType.COMPOSITE))
            throw OpexError.BadRequest.exception()

        val map = request.groupingBy { it }.eachCount()
        map.forEach { entry ->
            if (entry.value > 1)
                throw OpexError.BadRequest.exception()
        }
    }
}