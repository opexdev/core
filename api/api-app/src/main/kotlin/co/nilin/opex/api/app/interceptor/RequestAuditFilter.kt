package co.nilin.opex.api.app.interceptor

import com.fasterxml.jackson.databind.ObjectMapper
import io.netty.util.NetUtil
import io.opentelemetry.api.trace.Span
import io.opentelemetry.api.trace.propagation.W3CTraceContextPropagator
import io.opentelemetry.context.Context
import io.opentelemetry.context.propagation.TextMapGetter
import org.slf4j.LoggerFactory
import org.springframework.core.Ordered
import org.springframework.core.annotation.Order
import org.springframework.http.HttpHeaders
import org.springframework.security.core.context.ReactiveSecurityContextHolder
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken
import org.springframework.stereotype.Component
import org.springframework.web.reactive.HandlerMapping
import org.springframework.web.server.ServerWebExchange
import org.springframework.web.server.WebFilter
import org.springframework.web.server.WebFilterChain
import reactor.core.publisher.Mono
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.UUID


@Component
@Order(Ordered.LOWEST_PRECEDENCE)
class RequestAuditFilter(
    private val objectMapper: ObjectMapper
) : WebFilter {

    private val logger = LoggerFactory.getLogger(RequestAuditFilter::class.java)

    override fun filter(exchange: ServerWebExchange, chain: WebFilterChain): Mono<Void> = Mono.defer {
        val traceId = resolveTraceId(exchange.request.headers)
        ReactiveSecurityContextHolder.getContext()
            .map { context ->
                val authentication = context.authentication as? JwtAuthenticationToken
                authentication?.takeIf { it.isAuthenticated }?.token?.subject.orEmpty()
            }
            .defaultIfEmpty("")
            .flatMap { subject ->
                chain.filter(exchange).doFinally {
                    writeAuditLog(exchange, subject.takeIf(String::isNotBlank), traceId)
                }
            }
    }

    private fun writeAuditLog(exchange: ServerWebExchange, userId: String?, traceId: String) {
        val payload = mapOf(
            "date" to OffsetDateTime.now(ZoneOffset.UTC).toString(),
            "ip" to resolveClientIp(exchange),
            "method" to exchange.request.method.name(),
            "route" to exchange.getAttribute<Any>(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE)?.toString(),
            "responseStatus" to exchange.response.statusCode?.value(),
            "userId" to userId,
            "traceId" to traceId
        )
        runCatching {
            logger.info("API_REQUEST_AUDIT {}", objectMapper.writeValueAsString(payload))
        }.onFailure {
            logger.warn("Failed to write request audit log", it)
        }
    }

    private fun resolveTraceId(headers: HttpHeaders): String {
        val current = Span.current().spanContext
        if (current.isValid) return current.traceId

        val context = W3CTraceContextPropagator.getInstance().extract(Context.root(), headers, TraceHeaderGetter)
        val incoming = Span.fromContext(context).spanContext
        return if (incoming.isValid) incoming.traceId else UUID.randomUUID().toString().replace("-", "")
    }

    private object TraceHeaderGetter : TextMapGetter<HttpHeaders> {
        override fun keys(carrier: HttpHeaders): Iterable<String> = carrier.keys
        override fun get(carrier: HttpHeaders?, key: String): String? = carrier?.getFirst(key)
    }

    private fun resolveClientIp(exchange: ServerWebExchange): String? {
        val request = exchange.request
        val forwardedIps = sequenceOf(
            request.headers.getFirst("X-Real-IP"),
            request.headers.getFirst("X-Forwarded-For")?.substringBefore(",")
        )
        return forwardedIps.filterNotNull().map(String::trim)
            .firstOrNull { NetUtil.isValidIpV4Address(it) || NetUtil.isValidIpV6Address(it) }
            ?: request.remoteAddress?.address?.hostAddress
    }
}
