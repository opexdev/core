package co.nilin.opex.api.app.config

import co.nilin.opex.api.core.spi.APIKeyFilter
import co.nilin.opex.api.ports.binance.config.SecurityConfig
import co.nilin.opex.common.security.OpexFilterErrorHandler
import co.nilin.opex.common.security.TokenVersionStore
import com.nimbusds.jose.JWSAlgorithm
import com.nimbusds.jose.JWSHeader
import com.nimbusds.jose.crypto.RSASSASigner
import com.nimbusds.jose.jwk.JWKSet
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator
import com.nimbusds.jwt.JWTClaimsSet
import com.nimbusds.jwt.SignedJWT
import com.sun.net.httpserver.HttpServer
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.springframework.boot.test.util.TestPropertyValues
import org.springframework.boot.web.reactive.context.AnnotationConfigReactiveWebApplicationContext
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory
import org.springframework.data.redis.core.ReactiveStringRedisTemplate
import org.springframework.http.HttpMethod
import org.springframework.test.web.reactive.server.WebTestClient
import org.springframework.web.reactive.config.EnableWebFlux
import org.springframework.web.reactive.function.client.WebClient
import org.springframework.web.server.ServerWebExchange
import org.springframework.web.server.WebFilter
import org.springframework.web.server.WebFilterChain
import reactor.core.publisher.Mono
import java.net.InetSocketAddress
import java.util.*
import java.util.function.Supplier

/** The api must ask for the same report permissions as accounting-report itself. */
class SecurityConfigTest {

    @EnableWebFlux
    class Web

    companion object {
        /** No controller is registered here, so a request that passes security ends in 404. */
        private const val ALLOWED = 404
        private const val FORBIDDEN = 403
        private const val ISSUER = "http://issuer"

        private val key = RSAKeyGenerator(2048).keyID("test").generate()
        private val context = AnnotationConfigReactiveWebApplicationContext()
        private lateinit var keyServer: HttpServer
        private lateinit var client: WebTestClient

        @BeforeAll
        @JvmStatic
        fun start() {
            val keys = JWKSet(key.toPublicJWK()).toString().toByteArray()
            keyServer = HttpServer.create(InetSocketAddress("localhost", 0), 0).apply {
                createContext("/") { exchange ->
                    exchange.responseHeaders.add("Content-Type", "application/json")
                    exchange.sendResponseHeaders(200, keys.size.toLong())
                    exchange.responseBody.use { it.write(keys) }
                }
                start()
            }
            TestPropertyValues.of(
                "app.auth.cert-url=http://localhost:${keyServer.address.port}/", "app.auth.iss-url=$ISSUER"
            ).applyTo(context)
            context.register(Web::class.java, SecurityConfig::class.java, OpexFilterErrorHandler::class.java)
            context.registerBean(APIKeyFilter::class.java, Supplier { NoApiKey() })
            context.registerBean("keycloakWebClient", WebClient::class.java, Supplier { WebClient.create() })
            context.registerBean(TokenVersionStore::class.java, Supplier {
                // never started: without Redis the store accepts every token, which is all this test needs
                TokenVersionStore(ReactiveStringRedisTemplate(LettuceConnectionFactory()))
            })
            context.refresh()
            client = WebTestClient.bindToApplicationContext(context).build()
        }

        @AfterAll
        @JvmStatic
        fun stop() {
            context.close()
            keyServer.stop(0)
        }
    }

    class NoApiKey : APIKeyFilter, WebFilter {
        override fun filter(exchange: ServerWebExchange, chain: WebFilterChain): Mono<Void> = chain.filter(exchange)
    }

    private val reports = "/opex/v1/admin/accounting-report"
    private val operations = "$reports/external-operations"

    @Test
    fun givenReportPermission_whenReadReports_thenAllowedButNotExternalOperations() {
        listOf("$reports/summary", "$reports/report", "$reports/excel", "$reports/wallets/daily").forEach {
            assertEquals(ALLOWED, status(HttpMethod.GET, it, permission = "admin_accounting_report:read"))
            assertEquals(ALLOWED, status(HttpMethod.GET, it, permission = "all"))
            assertEquals(FORBIDDEN, status(HttpMethod.GET, it, permission = "admin_external_operation:read"))
            assertEquals(FORBIDDEN, status(HttpMethod.GET, it, role = "admin"))
        }
        assertEquals(FORBIDDEN, status(HttpMethod.GET, operations, permission = "admin_accounting_report:read"))
    }

    @Test
    fun givenExternalOperationPermission_whenUseExternalOperations_thenOnlyItsOwnActionAllowed() {
        val needed = mapOf(
            (HttpMethod.GET to operations) to "admin_external_operation:read",
            (HttpMethod.GET to "$operations/1") to "admin_external_operation:read",
            (HttpMethod.POST to operations) to "admin_external_operation:write",
            (HttpMethod.POST to "$operations/1/approve") to "admin_external_operation:approve",
            (HttpMethod.POST to "$operations/1/reverse") to "admin_external_operation:approve"
        )
        needed.forEach { (request, permission) ->
            needed.values.toSet().forEach {
                val expected = if (it == permission) ALLOWED else FORBIDDEN
                assertEquals(expected, status(request.first, request.second, permission = it), "$request with $it")
            }
            assertEquals(ALLOWED, status(request.first, request.second, permission = "all"))
        }
        assertEquals(FORBIDDEN, status(HttpMethod.POST, "$operations/1/approve/", permission = "admin_external_operation:write"))
    }

    private fun status(method: HttpMethod, path: String, permission: String? = null, role: String? = null): Int {
        val claims = JWTClaimsSet.Builder().subject("user").issuer(ISSUER).audience("web-app")
            .expirationTime(Date(System.currentTimeMillis() + 60_000))
            .claim("permissions", listOfNotNull(permission)).claim("roles", listOfNotNull(role)).build()
        val token = SignedJWT(JWSHeader.Builder(JWSAlgorithm.RS256).keyID(key.keyID).build(), claims)
            .apply { sign(RSASSASigner(key)) }.serialize()
        return client.method(method).uri(path).headers { it.setBearerAuth(token) }
            .exchange().returnResult(Void::class.java).rawStatusCode
    }
}
