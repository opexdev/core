package co.nilin.opex.wallet.ports.proxy.bcgateway.impl

import co.nilin.opex.wallet.core.inout.ChainRegexResponse
import co.nilin.opex.wallet.core.inout.CurrencyGatewayCommand
import co.nilin.opex.wallet.core.inout.GatewayData
import co.nilin.opex.wallet.core.inout.OnChainGatewayCommand
import co.nilin.opex.wallet.core.spi.InternalAddress
import co.nilin.opex.wallet.core.spi.AddressHolderProxy
import co.nilin.opex.wallet.core.spi.GatewayPersister
import org.springframework.web.util.UriComponentsBuilder
import kotlinx.coroutines.reactive.awaitFirst
import kotlinx.coroutines.reactive.awaitFirstOrNull
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.beans.factory.annotation.Value
import org.springframework.core.ParameterizedTypeReference
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Component
import org.springframework.web.reactive.function.client.WebClient
import org.springframework.web.reactive.function.client.WebClientResponseException
import org.springframework.web.reactive.function.client.bodyToMono
import java.net.URI

inline fun <reified T : Any> typeRef(): ParameterizedTypeReference<T> = object : ParameterizedTypeReference<T>() {}

@Component("onChainGateway")
class OnChainGatewayProxyGateway(@Qualifier("nlbWebClient") private val webClient: WebClient) : GatewayPersister, AddressHolderProxy {

    @Value("\${app.bc-gateway.url}")
    private lateinit var baseUrl: String

    private val logger = LoggerFactory.getLogger(OnChainGatewayProxyGateway::class.java)

    override suspend fun createGateway(
        currencyGateway: CurrencyGatewayCommand,
        internalToken: String?
    ): CurrencyGatewayCommand? {
        return webClient.post()
            .uri(URI.create("$baseUrl/crypto-currency/${currencyGateway.currencySymbol}/gateway"))

            .headers { httpHeaders ->
                run {
                    httpHeaders.add("Content-Type", "application/json");
                    internalToken?.let { httpHeaders.add("Authorization", "Bearer $it") }
                }
            }
            .bodyValue(currencyGateway)
            .retrieve()
            .onStatus({ t -> t.isError }, { it.createException() })
            .bodyToMono(typeRef<OnChainGatewayCommand>())
            .log()
            .awaitFirst()
    }

    override suspend fun updateGateway(
        currencyImp: CurrencyGatewayCommand,
        internalToken: String?
    ): CurrencyGatewayCommand? {
        return webClient.put()
            .uri(URI.create("$baseUrl/crypto-currency/${currencyImp.currencySymbol}/gateway/${currencyImp.gatewayUuid}"))
            .headers { httpHeaders ->
                run {
                    httpHeaders.add("Content-Type", "application/json");
                    internalToken?.let { httpHeaders.add("Authorization", "Bearer $it") }
                }
            }
            .bodyValue(currencyImp)
            .retrieve()
            .onStatus({ t -> t.isError }, { it.createException() })
            .bodyToMono(typeRef<OnChainGatewayCommand>())
            .log()
            .awaitFirst()
    }

    override suspend fun fetchGateways(currencySymbol: String?, internalToken: String?): List<CurrencyGatewayCommand>? {

        if (currencySymbol == null)
            return webClient.get()
                .uri(URI.create("$baseUrl/crypto-currency/gateways"))
                .headers { httpHeaders ->
                    run {
                        httpHeaders.add("Content-Type", "application/json");
                        internalToken?.let { httpHeaders.add("Authorization", "Bearer $it") }
                    }
                }
                .retrieve()
                .onStatus({ t -> t.isError }, { it.createException() })
                .bodyToMono(typeRef<List<OnChainGatewayCommand>>())
                .log()
                .awaitFirst()
        else
            return webClient.get()
                .uri(URI.create("$baseUrl/crypto-currency/${currencySymbol}/gateways"))
                .headers { httpHeaders ->
                    run {
                        httpHeaders.add("Content-Type", "application/json");
                        internalToken?.let { httpHeaders.add("Authorization", "Bearer $it") }
                    }
                }
                .retrieve()
                .onStatus({ t -> t.isError }, { it.createException() })
                .bodyToMono(typeRef<List<OnChainGatewayCommand>>())
                .log()
                .awaitFirst()
    }

    override suspend fun fetchGatewayDetail(
        implUuid: String,
        currencySymbol: String,
        internalToken: String?
    ): OnChainGatewayCommand? {
        return webClient.get()
            .uri(URI.create("$baseUrl/crypto-currency/${currencySymbol}/gateway/${implUuid}"))
            .headers { httpHeaders ->
                run {
                    httpHeaders.add("Content-Type", "application/json");
                    internalToken?.let { httpHeaders.add("Authorization", "Bearer $it") }
                }
            }
            .retrieve()
            .onStatus({ t -> t.isError }, { it.createException() })
            .bodyToMono(typeRef<OnChainGatewayCommand>())
            .log()
            .awaitFirst()
    }

    override suspend fun deleteGateway(implUuid: String, currencySymbol: String, internalToken: String?) {
        webClient.delete()
            .uri(URI.create("$baseUrl/crypto-currency/${currencySymbol}/gateway/${implUuid}"))
            .headers { httpHeaders ->
                run {
                    httpHeaders.add("Content-Type", "application/json");
                    internalToken?.let { httpHeaders.add("Authorization", "Bearer $it") }
                }
            }
            .retrieve()
            .onStatus({ t -> t.isError }, { it.createException() })
            .bodyToMono(typeRef<Void>())
            .log()
            .awaitFirstOrNull()


    }

    //After applying gateway concept in opex, we can remove this function and
    // use fetchGateway function instead of this service
    /// TODO:  temporary
    override suspend fun getWithdrawData(symbol: String, network: String): GatewayData {
        return webClient.get()
            .uri("$baseUrl/crypto-currency/$symbol/network/$network/withdrawData")
            .retrieve()
            .onStatus({ t -> t.isError }, { it.createException() })
            .bodyToMono<GatewayData>()
            .awaitFirst()
    }


    override suspend fun findHolder(token: String, address: String, chain: String, memo: String?): InternalAddress {
        val uri = UriComponentsBuilder.fromUriString("$baseUrl/v1/address/{address}/internal-holder")
            .queryParam("chain", "{chain}")
            .apply { if (!memo.isNullOrBlank()) queryParam("memo", "{memo}") }
            .encode().buildAndExpand(address, chain, memo).toUri()
        return webClient.get().uri(uri)
            .headers { it.setBearerAuth(token) }
            .retrieve()
            .bodyToMono<InternalAddress>()
            .awaitFirst()
    }

    override suspend fun getAddressRegex(network: String): String? {
        return try {
            webClient.get()
                .uri("$baseUrl/crypto-currency/chain/$network")
                .retrieve()
                .onStatus({ t -> t.isError && t != HttpStatus.NOT_FOUND }, { it.createException() })
                .bodyToMono(typeRef<ChainRegexResponse>())
                .awaitFirstOrNull()
                ?.addressRegex
        } catch (e: WebClientResponseException.NotFound) {
            // No such chain registered in bc-gateway — fail-open, same as a missing addressRegex.
            null
        }
    }
}
