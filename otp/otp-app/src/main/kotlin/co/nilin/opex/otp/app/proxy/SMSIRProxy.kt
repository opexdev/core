package co.nilin.opex.otp.app.proxy

import co.nilin.opex.common.OpexError
import co.nilin.opex.common.utils.LoggerDelegate
import co.nilin.opex.otp.app.data.SMSProviderType
import co.nilin.opex.otp.app.repository.SMSProviderRepository
import kotlinx.coroutines.reactor.awaitSingleOrNull
import org.springframework.http.MediaType
import org.springframework.stereotype.Component
import org.springframework.web.reactive.function.client.WebClient
import org.springframework.web.reactive.function.client.WebClientResponseException
import org.springframework.web.reactive.function.client.bodyToMono
import org.springframework.web.util.UriComponentsBuilder

@Component
class SMSIRProxy(
    private val webClient: WebClient,
    private val smsProviderRepository: SMSProviderRepository,
) : SMSProvider {

    override val type = SMSProviderType.SMSIR


    private val logger by LoggerDelegate()

    override suspend fun send(receiver: String, message: String): Boolean {
        val config = smsProviderRepository.findById(type.name)
            ?: throw OpexError.UnableToSendOTP.exception()

        val uri = UriComponentsBuilder
            .fromUriString("${config.baseUrl}/v1/send")
            .queryParam("username", config.username)
            .queryParam("password", config.password)
            .queryParam("mobile", receiver)
            .queryParam("line", config.sender)
            .queryParam("text", "Your OTP code is $message")
            .build()
            .toUri()

        return try {
            webClient.get()
                .uri(uri)
                .accept(MediaType.TEXT_PLAIN)
                .retrieve()
                .onStatus({ it.isError }) { it.createException() }
                .bodyToMono<String>()
                .awaitSingleOrNull()

            logger.debug("SMS sent via {}", type)
            true
        } catch (e: WebClientResponseException) {
            logger.error("SMS rejected by {} with HTTP status {}", type, e.statusCode.value())
            false
        } catch (e: Exception) {
            logger.error("Failed to send SMS via {} ({})", type, e.javaClass.simpleName)
            false
        }
    }
}