package co.nilin.opex.common.security

import co.nilin.opex.common.OpexError
import org.springframework.http.HttpHeaders
import org.springframework.security.core.context.ReactiveSecurityContextHolder
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.web.server.ServerWebExchange
import org.springframework.web.server.WebFilter
import org.springframework.web.server.WebFilterChain
import reactor.core.publisher.Mono

/**
 * Add it to the security chain before AUTHORIZATION, not as a bean: after a level up the old token lacks the
 * new permission, and the client has to see TokenOutdated (and renew) rather than PermissionDenied.
 */
class StaleTokenWebFilter(private val store: TokenVersionStore) : WebFilter {

    companion object {
        private const val TOKEN_ENDPOINTS = "/oauth/protocol/openid-connect/"
    }

    override fun filter(exchange: ServerWebExchange, chain: WebFilterChain): Mono<Void> {
        if (exchange.request.path.value().contains(TOKEN_ENDPOINTS))
            return chain.filter(exchange)

        return ReactiveSecurityContextHolder.getContext()
            .flatMap { ctx -> (ctx.authentication?.principal as? Jwt)?.let { store.isStale(it) } ?: Mono.just(false) }
            .defaultIfEmpty(false)
            .flatMap { stale -> if (stale) reject(exchange) else chain.filter(exchange) }
    }

    private fun reject(exchange: ServerWebExchange): Mono<Void> {
        val error = OpexError.TokenOutdated
        exchange.response.headers.set(
            HttpHeaders.WWW_AUTHENTICATE,
            "Bearer error=\"invalid_token\", error_description=\"${error.message}\""
        )
        return Mono.error(error.exception())
    }
}
