package co.nilin.opex.profile.ports.wallet.impl

import co.nilin.opex.profile.core.data.limitation.ActionLimitRule
import co.nilin.opex.profile.core.data.limitation.ActionLimitUsageResponse
import co.nilin.opex.profile.core.data.limitation.ResetActionLimitUsageRequest
import co.nilin.opex.profile.core.spi.WalletProxy
import kotlinx.coroutines.reactor.awaitSingle
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Component
import org.springframework.web.reactive.function.client.WebClient
import org.springframework.web.reactive.function.client.awaitBody

@Component
class WalletProxyImpl(
    @Qualifier("loadBalanced") loadBalancedWebClient: WebClient,
    @Qualifier("plainWebClient") plainWebClient: WebClient,
    @Value("\${app.wallet.url}") private val baseUrl: String
) : WalletProxy {

    private val webClient = if (baseUrl.startsWith("lb://")) loadBalancedWebClient else plainWebClient

    override suspend fun getActionLimitUsage(userId: String, rules: List<ActionLimitRule>): List<ActionLimitUsageResponse> =
        webClient.post().uri("$baseUrl/internal/action-limits/{userId}/usage", userId)
            .bodyValue(rules)
            .retrieve().awaitBody()

    override suspend fun resetActionLimitUsage(userId: String, resetBy: String, request: ResetActionLimitUsageRequest) {
        webClient.post().uri("$baseUrl/internal/action-limits/{userId}/usage/reset/{resetBy}", userId, resetBy)
            .bodyValue(request).retrieve().toBodilessEntity().awaitSingle()
    }
}
