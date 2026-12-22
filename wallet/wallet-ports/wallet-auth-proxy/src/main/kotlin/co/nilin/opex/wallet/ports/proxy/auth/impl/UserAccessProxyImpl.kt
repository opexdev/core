package co.nilin.opex.wallet.ports.proxy.auth.impl

import co.nilin.opex.common.OpexError
import co.nilin.opex.wallet.core.spi.TransferRecipient
import co.nilin.opex.wallet.core.spi.UserAccessProxy
import org.springframework.web.reactive.function.client.awaitBody
import kotlinx.coroutines.reactive.awaitFirstOrNull
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.beans.factory.annotation.Value
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.stereotype.Component
import org.springframework.web.reactive.function.client.WebClient
import org.springframework.web.reactive.function.client.WebClientResponseException
import reactor.core.publisher.Mono

@Component
class UserAccessProxyImpl(@Qualifier("nlbWebClient") private val webClient: WebClient) : UserAccessProxy {

    @Value("\${app.auth-gateway.url}")
    private lateinit var baseUrl: String

    override suspend fun findRecipient(token: String, username: String): TransferRecipient =
        webClient.get()
            .uri("$baseUrl/internal/user/recipient/{username}", username)
            .headers { it.setBearerAuth(token) }
            .retrieve()
            .onStatus({ it == HttpStatus.NOT_FOUND }) { Mono.error(OpexError.UserNotFound.exception()) }
            .awaitBody()

    override suspend fun getPermissions(uuid: String): Set<String> {
        return webClient.get()
            .uri("$baseUrl/internal/user/{uuid}/permissions", uuid)
            .accept(MediaType.APPLICATION_JSON)
            .retrieve()
            .bodyToMono(typeRef<List<String>>())
            .onErrorResume(WebClientResponseException::class.java) {
                if (it.statusCode == HttpStatus.NOT_FOUND) Mono.just(emptyList()) else Mono.error(it)
            }
            .awaitFirstOrNull()
            .orEmpty()
            .toSet()
    }
}
