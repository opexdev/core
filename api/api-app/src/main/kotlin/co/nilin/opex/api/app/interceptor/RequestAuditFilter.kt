package co.nilin.opex.api.app.interceptor

import co.nilin.opex.common.config.HttpTraceFilter
import com.fasterxml.jackson.databind.ObjectMapper
import io.netty.util.NetUtil
import org.slf4j.LoggerFactory
import org.springframework.core.Ordered
import org.springframework.core.annotation.Order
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


@Component
@Order(Ordered.LOWEST_PRECEDENCE)
class RequestAuditFilter(
    private val objectMapper: ObjectMapper
) : WebFilter {

    private val logger = LoggerFactory.getLogger(RequestAuditFilter::class.java)

    override fun filter(exchange: ServerWebExchange, chain: WebFilterChain): Mono<Void> = Mono.defer {
        val traceId = HttpTraceFilter.traceId(exchange)
        ReactiveSecurityContextHolder.getContext()
            .map { context ->
                val authentication = context.authentication as? JwtAuthenticationToken
                authentication?.takeIf { it.isAuthenticated }?.token?.subject.orEmpty()
            }
            .defaultIfEmpty("")
            .flatMap { subject ->
                exchange.response.beforeCommit {
                    val status = exchange.response.statusCode?.value() ?: 200
                    if (!HttpTraceFilter.omitHealthSuccess(exchange, status)) {
                        writeAuditLog(exchange, subject.takeIf(String::isNotBlank), traceId, status)
                    }
                    Mono.empty()
                }
                chain.filter(exchange)
            }
    }

    private fun writeAuditLog(exchange: ServerWebExchange, userId: String?, traceId: String, status: Int) {
        val payload = mapOf(
            "date" to OffsetDateTime.now(ZoneOffset.UTC).toString(),
            "ip" to resolveClientIp(exchange),
            "method" to exchange.request.method.name(),
            "route" to exchange.getAttribute<Any>(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE)?.toString(),
            "responseStatus" to status,
            "userId" to userId,
            "traceId" to traceId
        )
        runCatching {
            logger.info("API_REQUEST_AUDIT {}", objectMapper.writeValueAsString(payload))
        }.onFailure {
            logger.warn("Failed to write request audit log", it)
        }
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
