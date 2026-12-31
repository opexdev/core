package co.nilin.opex.api.ports.proxy.impl

import co.nilin.opex.api.core.inout.*
import co.nilin.opex.api.core.spi.ConfigProxy
import co.nilin.opex.common.OpexError
import co.nilin.opex.common.data.UserLanguage
import co.nilin.opex.common.data.WebConfig
import co.nilin.opex.common.utils.LanguageUtils.getUserLanguage
import co.nilin.opex.common.utils.LoggerDelegate
import kotlinx.coroutines.reactive.awaitFirstOrElse
import kotlinx.coroutines.reactive.awaitSingle
import kotlinx.coroutines.reactor.awaitSingleOrNull
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.beans.factory.annotation.Value
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpMethod
import org.springframework.http.MediaType
import org.springframework.stereotype.Component
import org.springframework.web.reactive.function.client.*
import reactor.core.publisher.Mono

@Component
class ConfigProxyImpl(@Qualifier("nlbWebClient") private val webClient: WebClient) : ConfigProxy {

    private val logger by LoggerDelegate()

    @Value("\${app.config.url}")
    private lateinit var baseUrl: String

    override suspend fun getWebConfig(): WebConfig {
        return webClient.get()
            .uri("$baseUrl/web/v1")
            .accept(MediaType.APPLICATION_JSON)
            .retrieve()
            .onStatus({ t -> t.isError }, { it.createException() })
            .bodyToMono<WebConfig>()
            .awaitFirstOrElse { throw OpexError.BadRequest.exception("Failed to get web config") }
    }

    override suspend fun updateWebConfig(
        token: String,
        request: UpdateWebConfigRequest
    ): WebConfig {
        return webClient.post()
            .uri("$baseUrl/web/v1")
            .accept(MediaType.APPLICATION_JSON)
            .header(HttpHeaders.AUTHORIZATION, "Bearer $token")
            .body(Mono.just(request))
            .retrieve()
            .onStatus({ t -> t.isError }, { it.createException() })
            .bodyToMono<WebConfig>()
            .awaitFirstOrElse { throw OpexError.BadRequest.exception() }
    }

    override suspend fun getUserLevelConfig(): List<UserLevelConfig> {
        val lang = UserLanguage.safeValueOf(getUserLanguage().awaitSingleOrNull()).toString()
        return webClient.get()
            .uri("$baseUrl/user-level/v1") {
                it.queryParam("language", lang)
                it.build()
            }
            .accept(MediaType.APPLICATION_JSON)
            .retrieve()
            .onStatus({ t -> t.isError }, { it.createException() })
            .bodyToFlux<UserLevelConfig>()
            .collectList()
            .awaitSingle()
    }

    override suspend fun updateUserLevelConfig(
        token: String,
        userLevelConfig: UserLevelConfig
    ): UserLevelConfig {
        return webClient.post()
            .uri("$baseUrl/user-level/v1")
            .accept(MediaType.APPLICATION_JSON)
            .header(HttpHeaders.AUTHORIZATION, "Bearer $token")
            .body(Mono.just(userLevelConfig))
            .retrieve()
            .onStatus({ t -> t.isError }, { it.createException() })
            .bodyToMono<UserLevelConfig>()
            .awaitFirstOrElse { throw OpexError.BadRequest.exception() }
    }

    override suspend fun deleteUserLevelConfig(
        token: String,
        userLevel: String,
        language: String
    ) {
        webClient.delete()
            .uri("$baseUrl/user-level/v1/${userLevel}/${language}")
            .accept(MediaType.APPLICATION_JSON)
            .header(HttpHeaders.AUTHORIZATION, "Bearer $token")
            .retrieve()
            .onStatus({ it.isError }) { response ->
                response.createException()
            }
            .awaitBodilessEntity()
    }

    override suspend fun getUserConfig(token: String): UserWebConfig {
        return webClient.get()
            .uri("$baseUrl/user/v1")
            .accept(MediaType.APPLICATION_JSON)
            .header(HttpHeaders.AUTHORIZATION, "Bearer $token")
            .retrieve()
            .onStatus({ t -> t.isError }, { it.createException() })
            .bodyToMono<UserWebConfig>()
            .awaitFirstOrElse { throw OpexError.BadRequest.exception("Failed to get user config") }
    }

    override suspend fun updateUserConfig(
        token: String,
        request: UpdateUserConfigRequest
    ): UserWebConfig {
        return webClient.post()
            .uri("$baseUrl/user/v1")
            .accept(MediaType.APPLICATION_JSON)
            .header(HttpHeaders.AUTHORIZATION, "Bearer $token")
            .body(Mono.just(request))
            .retrieve()
            .onStatus({ t -> t.isError }, { it.createException() })
            .bodyToMono<UserWebConfig>()
            .awaitFirstOrElse { throw OpexError.BadRequest.exception() }
    }

    override suspend fun getUserFavoritePair(token: String): Set<String> {
        return webClient.get()
            .uri("$baseUrl/user/v1/pair")
            .accept(MediaType.APPLICATION_JSON)
            .header(HttpHeaders.AUTHORIZATION, "Bearer $token")
            .retrieve()
            .onStatus({ t -> t.isError }, { it.createException() })
            .bodyToMono<Set<String>>()
            .awaitFirstOrElse { throw OpexError.BadRequest.exception("Failed to get user favorite pair") }
    }

    override suspend fun getPopularPairs(
        pairs: Set<String>, quote: String?, limit: Int,
    ): List<FavoritePairRank> {
        return webClient.post()
            .uri("$baseUrl/v1/market/favorite-pair-counts") {
                if (quote != null) it.queryParam("quote", quote)
                it.queryParam("limit", limit).build()
            }
            .contentType(MediaType.APPLICATION_JSON)
            .bodyValue(pairs)
            .retrieve()
            .bodyToMono<List<FavoritePairRank>>()
            .awaitSingle()
    }

    override suspend fun addUserFavoritePair(
        token: String,
        pair: String
    ): Set<String> {
        return webClient.post()
            .uri("$baseUrl/user/v1/pair/${pair}")
            .accept(MediaType.APPLICATION_JSON)
            .header(HttpHeaders.AUTHORIZATION, "Bearer $token")
            .retrieve()
            .onStatus({ t -> t.isError }, { it.createException() })
            .bodyToMono<Set<String>>()
            .awaitFirstOrElse { throw OpexError.BadRequest.exception() }
    }

    override suspend fun removeUserFavoritePair(
        token: String,
        pair: String
    ): Set<String> {
        return webClient.method(HttpMethod.DELETE)
            .uri("$baseUrl/user/v1/pair/${pair}")
            .contentType(MediaType.APPLICATION_JSON)
            .accept(MediaType.APPLICATION_JSON)
            .header(HttpHeaders.AUTHORIZATION, "Bearer $token")
            .retrieve()
            .onStatus({ it.isError }) { it.createException() }
            .bodyToMono<Set<String>>()
            .awaitFirstOrElse { throw OpexError.BadRequest.exception() }
    }

    override suspend fun getLocalizedPageMessages(page: UiPage?,language: String): List<LocalizedPageMessage?> {
        return webClient.get()
            .uri("$baseUrl/v1/page-messages") {
                if (page != null) it.queryParam("page", page)
                it.queryParam("language",language)
                it.build()
            }
            .accept(MediaType.APPLICATION_JSON)
            .retrieve()
            .onStatus({ t -> t.isError }, { it.createException() })
            .bodyToMono<List<LocalizedPageMessage?>>()
            .awaitFirstOrElse { throw OpexError.BadRequest.exception("Failed to get page message") }
    }

    override suspend fun getAllPageMessages(token: String): List<PageMessage> {
        return webClient.get()
            .uri("$baseUrl/admin/v1/page-messages")
            .accept(MediaType.APPLICATION_JSON)
            .header(HttpHeaders.AUTHORIZATION, "Bearer $token")
            .retrieve()
            .onStatus({ it.isError }, { it.createException() })
            .bodyToFlux<PageMessage>()
            .collectList()
            .awaitSingle()
    }

    override suspend fun getPageMessage(token: String, page: UiPage): PageMessage? {
        return webClient.get()
            .uri("$baseUrl/admin/v1/page-messages/$page")
            .accept(MediaType.APPLICATION_JSON)
            .header(HttpHeaders.AUTHORIZATION, "Bearer $token")
            .retrieve()
            .onStatus({ it.isError }, { it.createException() })
            .bodyToMono<PageMessage>()
            .awaitSingleOrNull()
    }

    override suspend fun createOrUpdatePageMessage(token: String, request: UpdatePageMessageRequest): PageMessage {
        return webClient.post()
            .uri("$baseUrl/admin/v1/page-messages")
            .accept(MediaType.APPLICATION_JSON)
            .header(HttpHeaders.AUTHORIZATION, "Bearer $token")
            .body(Mono.just(request))
            .retrieve()
            .onStatus({ it.isError }, { it.createException() })
            .bodyToMono<PageMessage>()
            .awaitFirstOrElse { throw OpexError.BadRequest.exception("Failed to create or update page message") }
    }

    override suspend fun deletePageMessage(token: String, page: UiPage) {
        webClient.delete()
            .uri("$baseUrl/admin/v1/page-messages/$page")
            .header(HttpHeaders.AUTHORIZATION, "Bearer $token")
            .retrieve()
            .onStatus({ it.isError }) { it.createException() }
            .awaitBodilessEntity()
    }

    override suspend fun getAppConfig(): AppConfig {
        return webClient.get()
            .uri("$baseUrl/v1/app-config")
            .accept(MediaType.APPLICATION_JSON)
            .retrieve()
            .onStatus({ t -> t.isError }, { it.createException() })
            .bodyToMono<AppConfig>()
            .awaitFirstOrElse { throw OpexError.BadRequest.exception("Failed to get app config") }
    }

    override suspend fun updateAppConfig(token: String, config: AppConfig): AppConfig {
        return webClient.post()
            .uri("$baseUrl/v1/app-config")
            .accept(MediaType.APPLICATION_JSON)
            .header(HttpHeaders.AUTHORIZATION, "Bearer $token")
            .body(Mono.just(config))
            .retrieve()
            .onStatus({ t -> t.isError }, { it.createException() })
            .bodyToMono<AppConfig>()
            .awaitFirstOrElse { throw OpexError.BadRequest.exception("Failed to update app config") }
    }
}

