package co.nilin.opex.profile.ports.otp.impl

import co.nilin.opex.profile.core.data.otp.TotpVerification
import co.nilin.opex.profile.core.data.otp.TotpStatus
import co.nilin.opex.profile.core.data.otp.NewOTPRequest
import co.nilin.opex.profile.core.data.otp.OTPVerifyResponse
import co.nilin.opex.profile.core.data.otp.TempOtpResponse
import co.nilin.opex.profile.core.data.otp.VerifyOTPRequest
import co.nilin.opex.profile.core.spi.OtpProxy
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.beans.factory.annotation.Value
import org.springframework.http.MediaType
import org.springframework.stereotype.Component
import org.springframework.web.reactive.function.BodyInserters
import org.springframework.web.reactive.function.client.WebClient
import org.springframework.web.reactive.function.client.awaitBody

@Component
class OtpProxyImpl(
    @Qualifier("loadBalanced") private val loadBalancedWebClient: WebClient,
    @Qualifier("plainWebClient") private val plainWebClient: WebClient
) : OtpProxy {

    @Value("\${app.otp.url}")
    private lateinit var baseUrl: String

    override suspend fun verifyTotp(userId: String, code: String): Boolean =
        resolveClient().post().uri("$baseUrl/totp/verify")
            .bodyValue(mapOf("userId" to userId, "code" to code))
            .retrieve().awaitBody<TotpVerification>().result

    override suspend fun totpStatus(userId: String): TotpStatus =
        resolveClient().get().uri("$baseUrl/totp/query/{id}?includeUri=false", userId)
            .retrieve().awaitBody()

    override suspend fun requestOtp(newOTPRequest: NewOTPRequest): TempOtpResponse {
        return resolveClient().post().uri("$baseUrl/otp")
            .contentType(MediaType.APPLICATION_JSON)
            .body(BodyInserters.fromValue(newOTPRequest))
            .retrieve()
            .awaitBody()
    }

    override suspend fun verifyOtp(verifyOTPRequest: VerifyOTPRequest): OTPVerifyResponse {
        val request = object {
            val userId = verifyOTPRequest.userId
            val action = verifyOTPRequest.action
            val receiver = verifyOTPRequest.receiver
            val otpCodes = verifyOTPRequest.otpCodes.map {
                object {
                    val type = it.type
                    val code = it.code
                }
            }
        }
        return resolveClient().post().uri("$baseUrl/otp/verify")
            .contentType(MediaType.APPLICATION_JSON)
            .body(BodyInserters.fromValue(request))
            .retrieve()
            .awaitBody()
    }

    private fun resolveClient(): WebClient {
        return if (baseUrl.startsWith("lb://")) loadBalancedWebClient else plainWebClient
    }
}
