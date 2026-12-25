package co.nilin.opex.otp.app.proxy

import co.nilin.opex.common.OpexError
import co.nilin.opex.common.utils.LoggerDelegate
import co.nilin.opex.otp.app.data.SMSProviderType
import co.nilin.opex.otp.app.repository.SMSProviderRepository
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import kotlinx.coroutines.reactor.awaitSingleOrNull
import org.springframework.beans.factory.annotation.Value
import org.springframework.http.MediaType
import org.springframework.stereotype.Component
import org.springframework.web.reactive.function.client.WebClient
import org.springframework.web.reactive.function.client.bodyToMono

@Component
class FarazSMSProxy(
    private val webClient: WebClient,
    private val smsProviderRepository: SMSProviderRepository,
    @Value("\${otp.sms.farazsms.base-url:https://api.iranpayamak.com}")
    private val defaultBaseUrl: String,
) : SMSProvider {

    override val type = SMSProviderType.FARAZSMS

    private val logger by LoggerDelegate()
    private val objectMapper = jacksonObjectMapper()

    override suspend fun send(receiver: String, message: String): Boolean {
        val config = smsProviderRepository.findById(type.name)
            ?: throw OpexError.UnableToSendOTP.exception()

        val apiKey = config.apiKey?.takeIf { it.isNotBlank() }
            ?: throw OpexError.UnableToSendOTP.exception()
        val sender = config.sender?.takeIf { it.isNotBlank() }
            ?: throw OpexError.UnableToSendOTP.exception()
        val baseUrl = config.baseUrl.trim().trimEnd('/').ifBlank { defaultBaseUrl.trimEnd('/') }
        val recipient = normalizeRecipient(receiver)
        val extra = parseExtraConfig(config.extraConfig)
        val patternCode = config.template?.takeIf { it.isNotBlank() }

        return try {
            val response = if (patternCode != null) {
                postJson(
                    url = "$baseUrl$PATTERN_PATH",
                    apiKey = apiKey,
                    body = PatternRequest(
                        code = patternCode,
                        recipient = recipient,
                        attributes = mapOf(extra.variable to message),
                        line_number = sender,
                        number_format = extra.numberFormat,
                    )
                )
            } else {
                postJson(
                    url = "$baseUrl$SIMPLE_PATH",
                    apiKey = apiKey,
                    body = SimpleRequest(
                        text = message,
                        recipients = listOf(recipient),
                        line_number = sender,
                        number_format = extra.numberFormat,
                    )
                )
            }

            val succeeded = isSuccessResponse(response)
            if (succeeded) {
                logger.debug("Message sent to receiver $receiver.\n$response")
            } else {
                logger.error("Faraz SMS rejected the message for receiver $receiver.\n$response")
            }
            succeeded
        } catch (e: Exception) {
            logger.error("Failed to send SMS", e)
            false
        }
    }

    private suspend fun postJson(url: String, apiKey: String, body: Any): String? {
        return webClient.post()
            .uri(url)
            .header(API_KEY_HEADER, apiKey)
            .contentType(MediaType.APPLICATION_JSON)
            .accept(MediaType.APPLICATION_JSON)
            .bodyValue(body)
            .retrieve()
            .onStatus({ it.isError }) { it.createException() }
            .bodyToMono<String>()
            .awaitSingleOrNull()
    }

    private fun isSuccessResponse(response: String?): Boolean {
        if (response.isNullOrBlank()) {
            return false
        }
        return try {
            val node: JsonNode = objectMapper.readTree(response)
            node.path("status").asText().equals("success", ignoreCase = true)
        } catch (e: Exception) {
            logger.error("Failed to parse Faraz SMS response", e)
            false
        }
    }

    private fun parseExtraConfig(extraConfig: String?): ExtraConfig {
        if (extraConfig.isNullOrBlank()) {
            return ExtraConfig()
        }
        return try {
            val node = objectMapper.readTree(extraConfig)
            if (node.isObject) {
                ExtraConfig(
                    variable = node.path("variable").asText(DEFAULT_VARIABLE).ifBlank { DEFAULT_VARIABLE },
                    numberFormat = node.path("number_format").asText(DEFAULT_NUMBER_FORMAT)
                        .ifBlank { DEFAULT_NUMBER_FORMAT },
                )
            } else {
                ExtraConfig(variable = extraConfig.trim())
            }
        } catch (_: Exception) {
            ExtraConfig(variable = extraConfig.trim())
        }
    }

    companion object {
        const val DEFAULT_BASE_URL = "https://api.iranpayamak.com"
        const val API_KEY_HEADER = "Api-Key"
        const val PATTERN_PATH = "/ws/v1/sms/pattern"
        const val SIMPLE_PATH = "/ws/v1/sms/simple"
        const val DEFAULT_VARIABLE = "code"
        const val DEFAULT_NUMBER_FORMAT = "english"

        fun normalizeRecipient(receiver: String): String {
            val digits = receiver.filter { it.isDigit() }
            return when {
                digits.startsWith("98") && digits.length == 12 -> "0${digits.substring(2)}"
                digits.startsWith("9") && digits.length == 10 -> "0$digits"
                else -> digits.ifBlank { receiver }
            }
        }
    }

    data class PatternRequest(
        val code: String,
        val recipient: String,
        val attributes: Map<String, String>,
        val line_number: String,
        val number_format: String,
    )

    data class SimpleRequest(
        val text: String,
        val recipients: List<String>,
        val line_number: String,
        val number_format: String,
    )

    data class ExtraConfig(
        val variable: String = DEFAULT_VARIABLE,
        val numberFormat: String = DEFAULT_NUMBER_FORMAT,
    )
}
