package co.nilin.opex.common.tracing

import io.opentelemetry.api.common.AttributeKey
import io.opentelemetry.api.trace.Span
import org.springframework.core.Ordered
import org.springframework.security.core.Authentication
import org.springframework.security.core.context.ReactiveSecurityContextHolder
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken
import org.springframework.stereotype.Component
import org.springframework.web.server.ServerWebExchange
import org.springframework.web.server.WebFilter
import org.springframework.web.server.WebFilterChain
import reactor.core.publisher.Mono

/**
 * Tags the server span of every authenticated request with the user id, so traces can be searched by user
 * in Jaeger (Tags: `enduser.id=<user id>`).
 *
 * The user id is `Authentication.name` — the Keycloak `sub` claim, the same id the controllers use.
 *
 * Without the OpenTelemetry Java agent, [Span.current] is a no-op span and this filter does nothing.
 * It runs after Spring Security's filter chain (order -100), so the security context is already populated.
 */
@Component
class TraceUserWebFilter : WebFilter, Ordered {

    override fun getOrder(): Int = Ordered.LOWEST_PRECEDENCE

    override fun filter(exchange: ServerWebExchange, chain: WebFilterChain): Mono<Void> {
        // Server span of this request; captured here because the security context is read asynchronously.
        val span = Span.current()
        if (!span.spanContext.isValid) return chain.filter(exchange)

        return ReactiveSecurityContextHolder.getContext()
            .mapNotNull { it.authentication }
            .filter { it.isAuthenticated }
            .doOnNext { tag(span, it) }
            .onErrorResume { Mono.empty() } // tracing must never break a request
            .then(chain.filter(exchange))
    }

    private fun tag(span: Span, authentication: Authentication) {
        try {
            val jwt = authentication.principal as? Jwt ?: return

            jwt.subject?.let { span.setAttribute(ENDUSER_ID, it) }
            jwt.getClaimAsString("mobile")?.let { span.setAttribute(ENDUSER_MOBILE, it) }
        } catch (e: Throwable) {
            // tracing must never break a request
        }
    }

    companion object {
        // OpenTelemetry semantic convention for the authenticated user
        private val ENDUSER_ID: AttributeKey<String> = AttributeKey.stringKey("enduser.id")
        private val ENDUSER_MOBILE: AttributeKey<String> = AttributeKey.stringKey("enduser.mobile")
    }
}
