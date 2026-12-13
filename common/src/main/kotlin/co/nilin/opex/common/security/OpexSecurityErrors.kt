package co.nilin.opex.common.security

import co.nilin.opex.common.OpexError
import co.nilin.opex.utility.error.DefaultErrorTranslator
import co.nilin.opex.utility.error.data.OpexException
import co.nilin.opex.utility.error.spi.ErrorTranslator
import com.fasterxml.jackson.databind.ObjectMapper
import org.springframework.beans.factory.ObjectProvider
import org.springframework.boot.autoconfigure.AutoConfiguration
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication
import org.springframework.boot.web.reactive.error.ErrorWebExceptionHandler
import org.springframework.core.annotation.Order
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.security.config.web.server.ServerHttpSecurity
import org.springframework.security.oauth2.core.OAuth2AuthenticationException
import org.springframework.security.web.server.ServerAuthenticationEntryPoint
import org.springframework.web.server.ServerWebExchange
import reactor.core.publisher.Mono

/** Denied requests throw an [OpexError] instead of Spring Security's empty 401/403. */
fun ServerHttpSecurity.opexErrorResponses(): ServerHttpSecurity {
    val unauthorized = ServerAuthenticationEntryPoint { exchange, ex ->
        val reason = (ex as? OAuth2AuthenticationException)?.let { " error=\"${it.error.errorCode}\"" }.orEmpty()
        exchange.response.headers.set(HttpHeaders.WWW_AUTHENTICATE, "Bearer$reason")
        Mono.error(OpexError.UnAuthorized.exception())
    }
    return exceptionHandling {
        it.accessDeniedHandler { _, _ -> Mono.error(OpexError.PermissionDenied.exception()) }
        it.authenticationEntryPoint(unauthorized)
    }
        // invalid or expired tokens are answered by the resource server itself
        .oauth2ResourceServer { it.authenticationEntryPoint(unauthorized) }
}

/**
 * The Opex error handler only sees exceptions thrown in controllers; this renders the ones thrown in
 * web filters and Spring Security (above) the same way.
 */
@AutoConfiguration
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.REACTIVE)
@Order(-2)
class OpexFilterErrorHandler(
    translator: ObjectProvider<ErrorTranslator>,
    objectMapper: ObjectProvider<ObjectMapper>
) : ErrorWebExceptionHandler {

    private val translator = translator.ifAvailable ?: DefaultErrorTranslator()
    private val objectMapper = objectMapper.ifAvailable ?: ObjectMapper()

    override fun handle(exchange: ServerWebExchange, ex: Throwable): Mono<Void> {
        if (ex !is OpexException || exchange.response.isCommitted) return Mono.error(ex)

        return translator.translate(ex).flatMap { error ->
            val response = exchange.response
            // setRawStatusCode exists in Spring 5 and 6; setStatusCode changed its parameter type between them
            @Suppress("DEPRECATION")
            response.setRawStatusCode(error.status?.value() ?: 500)
            response.headers.contentType = MediaType.APPLICATION_JSON
            response.writeWith(Mono.just(response.bufferFactory().wrap(objectMapper.writeValueAsBytes(error))))
        }
    }
}
