package co.nilin.opex.auth.service

import co.nilin.opex.auth.data.LogoutEvent
import co.nilin.opex.auth.kafka.AuthEventProducer
import co.nilin.opex.auth.proxy.KeycloakProxy
import kotlinx.coroutines.reactor.awaitSingle
import org.springframework.stereotype.Service
import reactor.core.publisher.Mono

@Service
class LogoutService(
    private val keycloakProxy: KeycloakProxy,
    private val authEventProducer: AuthEventProducer,
) {

    suspend fun logout(userId: String, sessionId: String) {
        keycloakProxy.logoutSession(userId, sessionId)
        sendLogoutEvent(userId, sessionId)
    }

    suspend fun logoutSession(uuid: String, sessionId: String) {
        keycloakProxy.logoutSession(uuid, sessionId)
    }

    suspend fun logoutOthers(uuid: String, currentSessionId: String) {
        keycloakProxy.logoutOthers(uuid, currentSessionId)
        sendLogoutEvent(uuid, currentSessionId, true)
    }

    suspend fun logoutAll(uuid: String) {
        keycloakProxy.logoutAll(uuid)
        val event = LogoutEvent(uuid, sessionId = null, logoutOthers = true)
        Mono.fromFuture(authEventProducer.send(event)).awaitSingle()
    }


    private fun sendLogoutEvent(userId: String, sessionState: String?, others: Boolean? = false) {
        authEventProducer.send(
            LogoutEvent(
                userId,
                sessionState,
                others
            )
        )
    }
}