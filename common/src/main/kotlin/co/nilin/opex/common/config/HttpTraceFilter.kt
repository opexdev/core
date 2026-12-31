package co.nilin.opex.common.config

import co.nilin.opex.utility.error.data.OpexException

import io.opentelemetry.api.trace.Span
import io.opentelemetry.api.trace.SpanContext
import io.opentelemetry.api.trace.TraceFlags
import io.opentelemetry.api.trace.TraceState
import io.opentelemetry.api.trace.propagation.W3CTraceContextPropagator
import io.opentelemetry.context.Context
import io.opentelemetry.context.propagation.TextMapGetter
import org.slf4j.LoggerFactory
import org.springframework.core.Ordered
import org.springframework.core.annotation.Order
import org.springframework.http.HttpHeaders
import org.springframework.stereotype.Component
import org.springframework.web.reactive.HandlerMapping
import org.springframework.web.reactive.function.client.ClientRequest
import org.springframework.web.reactive.function.client.ExchangeFilterFunction
import org.springframework.web.server.ServerWebExchange
import org.springframework.web.server.WebFilter
import org.springframework.web.server.WebFilterChain
import reactor.core.publisher.Mono
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
class HttpTraceFilter : WebFilter {
    private val logger = LoggerFactory.getLogger(HttpTraceFilter::class.java)

    override fun filter(exchange: ServerWebExchange, chain: WebFilterChain): Mono<Void> = Mono.defer {
        val span = resolve(exchange.request.headers)
        val started = System.nanoTime()
        val errorType = AtomicReference<String>()
        exchange.attributes[TRACE_CONTEXT] = span
        exchange.response.beforeCommit {
            val status = exchange.response.rawStatusCode ?: 200
            if (!omitHealthSuccess(exchange, status)) {
                val route = exchange.getAttribute<Any>(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE)
                    ?: "[unmatched]"
                logger.info(
                    "HTTP_TRACE traceId={} method={} route={} status={} durationMs={} error={}",
                    span.traceId, exchange.request.method, route, status,
                    TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started), errorType.get() ?: "-"
                )
            }
            Mono.empty()
        }
        chain.filter(exchange)
            .doOnError { errorType.compareAndSet(null, errorLabel(it)) }
            .contextWrite { it.put(TRACE_CONTEXT, span).put(ERROR_CONTEXT, errorType) }
    }

    companion object {
        private const val TRACE_CONTEXT = "co.nilin.opex.httpTrace"
        private const val ERROR_CONTEXT = "co.nilin.opex.httpTrace.error"
        private val propagator = W3CTraceContextPropagator.getInstance()

        fun recordOpexError(error: OpexException): Mono<Void> = Mono.deferContextual { context ->
            if (context.hasKey(ERROR_CONTEXT)) {
                context.get<AtomicReference<String>>(ERROR_CONTEXT).set(errorLabel(error))
            }
            Mono.empty()
        }

        private fun errorLabel(error: Throwable): String =
            if (error is OpexException) "${error.error.errorName()}(${error.error.code()})"
            else error.javaClass.simpleName

        fun traceId(exchange: ServerWebExchange): String =
            (exchange.getAttribute<SpanContext>(TRACE_CONTEXT) ?: resolve(exchange.request.headers)).traceId

        fun traceId(headers: HttpHeaders): String = resolve(headers).traceId

        fun isHealthPath(path: String): Boolean =
            path == "/actuator/health" || path.startsWith("/actuator/health/")

        fun omitHealthSuccess(exchange: ServerWebExchange, status: Int): Boolean =
            status in 200..299 && isHealthPath(exchange.request.path.pathWithinApplication().value())

        internal fun propagate(): ExchangeFilterFunction = ExchangeFilterFunction { request, next ->
            Mono.deferContextual { context ->
                if (!context.hasKey(TRACE_CONTEXT)) {
                    next.exchange(request)
                } else {
                    val span = context.get<SpanContext>(TRACE_CONTEXT)
                    val outbound = ClientRequest.from(request)
                    propagator.inject(Context.root().with(Span.wrap(span)), outbound) { carrier, key, value ->
                        carrier?.headers { it.set(key, value) }
                    }
                    next.exchange(outbound.build())
                }
            }
        }

        private fun resolve(headers: HttpHeaders): SpanContext {
            val active = Span.current().spanContext
            if (active.isValid) return active
            val incoming = Span.fromContext(propagator.extract(Context.root(), headers, HeaderGetter)).spanContext
            return SpanContext.create(
                if (incoming.isValid) incoming.traceId else newId(),
                newId().take(16),
                incoming.traceFlags,
                if (incoming.isValid) incoming.traceState else TraceState.getDefault()
            )
        }

        private fun newId(): String = UUID.randomUUID().toString().replace("-", "")

        private object HeaderGetter : TextMapGetter<HttpHeaders> {
            override fun keys(carrier: HttpHeaders): Iterable<String> = carrier.keys
            override fun get(carrier: HttpHeaders?, key: String): String? = carrier?.getFirst(key)
        }
    }
}
