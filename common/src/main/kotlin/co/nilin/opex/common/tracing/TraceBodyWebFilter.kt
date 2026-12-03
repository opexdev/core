package co.nilin.opex.common.tracing

import io.opentelemetry.api.common.AttributeKey
import io.opentelemetry.api.trace.Span
import org.reactivestreams.Publisher
import org.springframework.beans.factory.annotation.Value
import org.springframework.core.Ordered
import org.springframework.core.io.buffer.DataBuffer
import org.springframework.http.MediaType
import org.springframework.http.server.reactive.ServerHttpRequestDecorator
import org.springframework.http.server.reactive.ServerHttpResponseDecorator
import org.springframework.stereotype.Component
import org.springframework.web.server.ServerWebExchange
import org.springframework.web.server.WebFilter
import org.springframework.web.server.WebFilterChain
import org.springframework.web.util.pattern.PathPattern
import org.springframework.web.util.pattern.PathPatternParser
import reactor.core.publisher.Flux
import reactor.core.publisher.Mono
import java.io.ByteArrayOutputStream
import java.util.concurrent.atomic.AtomicBoolean


@Component
class TraceBodyWebFilter(
    @Value("\${opex.tracing.body.enabled:true}")
    private val enabled: Boolean,
    @Value("\${opex.tracing.body.max-size:4096}")
    private val maxSize: Int,
    @Value("\${opex.tracing.body.exclude-paths:/actuator/**}")
    excludePaths: List<String>,
    @Value("\${opex.tracing.body.mask-keys:password,secret,otp,token,authorization}")
    maskKeys: List<String>,
) : WebFilter, Ordered {

    private val excluded: List<PathPattern> = excludePaths.map { it.trim() }.filter { it.isNotEmpty() }
        .map { PathPatternParser.defaultInstance.parse(it) }

    // "anyKeyContainingAMaskWord": "string" | number | true/false/null  ->  "key":"***"
    private val maskRegex: Regex? = maskKeys.map { it.trim() }.filter { it.isNotEmpty() }
        .takeIf { it.isNotEmpty() }
        ?.joinToString("|") { Regex.escape(it) }
        ?.let {
            Regex(
                "(\"[^\"]*(?:$it)[^\"]*\"\\s*:\\s*)(\"(?:[^\"\\\\]|\\\\.)*\"|-?\\d+(?:\\.\\d+)?|true|false|null)",
                RegexOption.IGNORE_CASE
            )
        }

    override fun getOrder(): Int = Ordered.HIGHEST_PRECEDENCE + 10

    override fun filter(exchange: ServerWebExchange, chain: WebFilterChain): Mono<Void> {
        if (!enabled) return chain.filter(exchange)

        val span = Span.current()
        if (!span.spanContext.isValid) return chain.filter(exchange)

        val path = exchange.request.path.pathWithinApplication()
        if (excluded.any { it.matches(path) }) return chain.filter(exchange)

        val request = object : ServerHttpRequestDecorator(exchange.request) {
            override fun getBody(): Flux<DataBuffer> {
                if (!isText(delegate.headers.contentType)) return super.getBody()
                val capture = BodyCapture(maxSize)
                val done = AtomicBoolean(false)
                return super.getBody()
                    .doOnNext { capture.append(it) }
                    .doFinally { if (done.compareAndSet(false, true)) record(span, REQUEST_BODY, capture) }
            }
        }

        val response = object : ServerHttpResponseDecorator(exchange.response) {
            override fun writeWith(body: Publisher<out DataBuffer>): Mono<Void> {
                if (!isText(delegate.headers.contentType)) return super.writeWith(body)
                val capture = BodyCapture(maxSize)
                val done = AtomicBoolean(false)
                val captured = Flux.from(body)
                    .doOnNext { capture.append(it) }
                    // recorded when the body has been produced, before the server span ends
                    .doFinally { if (done.compareAndSet(false, true)) record(span, RESPONSE_BODY, capture) }
                return super.writeWith(captured)
            }
        }

        return chain.filter(exchange.mutate().request(request).response(response).build())
    }

    private fun isText(type: MediaType?): Boolean {
        if (type == null) return false
        return type.isCompatibleWith(MediaType.APPLICATION_JSON) ||
                type.subtype.endsWith("+json") ||
                type.type == "text"
    }

    private fun record(span: Span, key: AttributeKey<String>, capture: BodyCapture) {
        try {
            if (capture.isEmpty()) return
            var text = capture.text()
            maskRegex?.let { text = it.replace(text) { m -> "${m.groupValues[1]}\"***\"" } }
            if (capture.truncated) text += " …[truncated, ${capture.total} bytes]"
            span.setAttribute(key, text)
        } catch (e: Throwable) {
            // tracing must never break a request
        }
    }

    /** Keeps the first [max] bytes of a streamed body without consuming the buffers. */
    private class BodyCapture(private val max: Int) {
        private val out = ByteArrayOutputStream()
        var truncated = false
            private set
        var total = 0L
            private set

        fun append(buffer: DataBuffer) {
            try {
                val readable = buffer.readableByteCount()
                total += readable
                val take = minOf(readable, max - out.size()).coerceAtLeast(0)
                val start = buffer.readPosition()
                for (i in 0 until take) out.write(buffer.getByte(start + i).toInt())
                if (take < readable) truncated = true
            } catch (e: Throwable) {
                truncated = true
            }
        }

        fun isEmpty() = out.size() == 0
        fun text(): String = String(out.toByteArray(), Charsets.UTF_8)
    }

    companion object {
        private val REQUEST_BODY: AttributeKey<String> = AttributeKey.stringKey("http.request.body")
        private val RESPONSE_BODY: AttributeKey<String> = AttributeKey.stringKey("http.response.body")
    }
}
