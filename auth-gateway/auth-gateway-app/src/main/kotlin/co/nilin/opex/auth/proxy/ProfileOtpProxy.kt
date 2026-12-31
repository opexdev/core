package co.nilin.opex.auth.proxy

import co.nilin.opex.common.config.SharedWebClientConfiguration
import co.nilin.opex.auth.model.OTPType
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Component
import org.springframework.web.reactive.function.client.awaitBodilessEntity
import org.springframework.web.reactive.function.client.awaitBody

@Component
class ProfileOtpProxy(
    @Value("\${app.profile.url:http://opex-profile}") url: String
) {
    data class Settings(val login: OTPType, val version: Long)

    private val client = SharedWebClientConfiguration.builder().baseUrl("$url/internal/otp-settings")
        .build()

    suspend fun get(userId: String): Settings =
        client.get().uri("/{id}", userId).retrieve().awaitBody()

    suspend fun initialize(userId: String, login: OTPType, legacy: Boolean = false): Boolean =
        client.post().uri("/{id}/{login}?legacy={legacy}", userId, login, legacy).retrieve().awaitBody()

    suspend fun update(userId: String, login: OTPType, version: Long) {
        client.put().uri("/{id}", userId).bodyValue(Settings(login, version)).retrieve().awaitBodilessEntity()
    }
}
