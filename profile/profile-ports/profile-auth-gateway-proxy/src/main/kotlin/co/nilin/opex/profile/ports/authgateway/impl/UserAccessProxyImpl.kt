package co.nilin.opex.profile.ports.authgateway.impl

import co.nilin.opex.profile.core.spi.UserAccessProxy
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Component
import org.springframework.web.reactive.function.client.WebClient
import org.springframework.web.reactive.function.client.awaitBody

@Component
class UserAccessProxyImpl(
    @Qualifier("loadBalanced") loadBalancedWebClient: WebClient,
    @Qualifier("plainWebClient") plainWebClient: WebClient,
    @Value("\${app.auth-gateway.url}") private val baseUrl: String
) : UserAccessProxy {

    private val webClient = if (baseUrl.startsWith("lb://")) loadBalancedWebClient else plainWebClient

    override suspend fun getRoles(uuid: String): List<String> =
        webClient.get().uri("$baseUrl/internal/user/{uuid}/roles", uuid)
            .retrieve().awaitBody()

    override suspend fun getPermissions(uuid: String): Set<String> =
        webClient.get().uri("$baseUrl/internal/user/{uuid}/permissions", uuid)
            .retrieve().awaitBody<List<String>>().toSet()
}
