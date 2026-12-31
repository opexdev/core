package co.nilin.opex.wallet.ports.proxy.profile.impl

import co.nilin.opex.wallet.core.inout.profile.Profile
import co.nilin.opex.wallet.core.inout.otp.OTPType
import co.nilin.opex.wallet.core.spi.ProfileProxy
import co.nilin.opex.wallet.core.model.ActionLimitRule
import co.nilin.opex.wallet.core.model.LimitAction
import kotlinx.coroutines.reactive.awaitFirst
import kotlinx.coroutines.reactive.awaitFirstOrNull
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.beans.factory.annotation.Value
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.stereotype.Component
import org.springframework.web.reactive.function.client.WebClient
import org.springframework.web.reactive.function.client.awaitBody
import org.springframework.web.util.UriComponentsBuilder
import java.net.URI

@Component
class ProfileProxyImpl(@Qualifier("nlbWebClient") private val webClient: WebClient) : ProfileProxy {

    @Value("\${app.profile.url}")
    private lateinit var baseUrl: String

    override suspend fun getEffectiveActionLimits(userUuid: String, action: LimitAction, userLevel: String?): List<ActionLimitRule> =
        webClient.get().uri("$baseUrl/internal/action-limits/{userUuid}/{action}") { builder ->
            if (userLevel != null) builder.queryParam("userLevel", userLevel)
            builder.build(userUuid, action.name)
        }
            .retrieve().awaitBody()

    private data class Settings(val withdraw: Set<OTPType>)

    override suspend fun withdrawMethods(token: String): Set<OTPType> =
        webClient.get().uri("$baseUrl/otp-settings")
            .headers { it.setBearerAuth(token) }
            .retrieve().awaitBody<Settings>().withdraw

    override suspend fun getProfile(token: String): Profile {
        return webClient.get()
            .uri("$baseUrl/personal-data")
            .headers { it.setBearerAuth(token) }
            .retrieve()
            .awaitBody()
    }

    override suspend fun verifyBankAccountOwnership(
        token: String,
        cardNumber: String?,
        iban: String?
    ): Boolean {
        val params = buildString {
            val query = listOfNotNull(
                cardNumber?.takeIf { it.isNotBlank() }?.let { "cardNumber=$it" },
                iban?.takeIf { it.isNotBlank() }?.let { "iban=$it" }
            ).joinToString("&")

            append("$baseUrl/bank-account/ownership")
            if (query.isNotEmpty()) append("?$query")
        }

        return webClient.get()
            .uri(URI.create(params))
            .header(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE)
            .header(HttpHeaders.AUTHORIZATION, "Bearer $token")
            .retrieve()
            .onStatus({ it.isError }, { it.createException() })
            .bodyToMono(Boolean::class.java)
            .awaitFirst()
    }

    override suspend fun findAccountOwner(accountNumber: String?, iban: String?): String? {
        val uri = UriComponentsBuilder.fromUriString("$baseUrl/bank-account/owner")
            .apply {
                accountNumber?.takeIf { it.isNotBlank() }?.let { queryParam("accountNumber", it) }
                iban?.takeIf { it.isNotBlank() }?.let { queryParam("iban", it) }
            }
            .build()
            .encode()
            .toUri()
        return webClient.get()
            .uri(uri)
            .header(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE)
            .retrieve()
            .onStatus({ it.isError }, { it.createException() })
            .bodyToMono(String::class.java)
            .awaitFirstOrNull()
    }
}
