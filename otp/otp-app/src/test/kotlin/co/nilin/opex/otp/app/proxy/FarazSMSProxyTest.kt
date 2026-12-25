package co.nilin.opex.otp.app.proxy

import co.nilin.opex.otp.app.data.SMSProviderType
import co.nilin.opex.otp.app.model.SMSProvider as SMSProviderConfig
import co.nilin.opex.otp.app.repository.SMSProviderRepository
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.Mockito
import org.springframework.web.reactive.function.client.WebClient
import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicReference

class FarazSMSProxyTest {

    private val repository = Mockito.mock(SMSProviderRepository::class.java)
    private val objectMapper = jacksonObjectMapper()
    private val capturedPath = AtomicReference<String>()
    private val capturedApiKey = AtomicReference<String>()
    private val capturedAccept = AtomicReference<String>()
    private val capturedContentType = AtomicReference<String>()
    private val capturedBody = AtomicReference<String>()

    private lateinit var server: HttpServer
    private lateinit var proxy: FarazSMSProxy
    private var responseStatus = 200
    private var responseBody = """{"status":"success","message":"","data":{"id":1}}"""

    @BeforeEach
    fun setUp() {
        capturedPath.set(null)
        capturedApiKey.set(null)
        capturedAccept.set(null)
        capturedContentType.set(null)
        capturedBody.set(null)
        responseStatus = 200
        responseBody = """{"status":"success","message":"","data":{"id":1}}"""

        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange -> handle(exchange) }
        server.start()

        proxy = FarazSMSProxy(
            webClient = WebClient.builder().build(),
            smsProviderRepository = repository,
            defaultBaseUrl = "http://127.0.0.1:${server.address.port}",
        )
    }

    @AfterEach
    fun tearDown() {
        server.stop(0)
    }

    @Test
    fun sendUsesPatternEndpointWhenTemplateIsConfigured(): Unit = runBlocking {
        stubConfig(
            template = "otp-pattern",
            extraConfig = """{"variable":"code","number_format":"english"}""",
        )

        val success = proxy.send("+989121234567", "123456")

        assertTrue(success)
        assertEquals(FarazSMSProxy.PATTERN_PATH, capturedPath.get())
        assertEquals("test-api-key", capturedApiKey.get())
        assertEquals("application/json", capturedAccept.get())
        assertTrue(capturedContentType.get().startsWith("application/json"))

        val body = objectMapper.readTree(capturedBody.get())
        assertEquals("otp-pattern", body.path("code").asText())
        assertEquals("09121234567", body.path("recipient").asText())
        assertEquals("30001234", body.path("line_number").asText())
        assertEquals("english", body.path("number_format").asText())
        assertEquals("123456", body.path("attributes").path("code").asText())
    }

    @Test
    fun sendFallsBackToSimpleSmsWhenTemplateIsMissing(): Unit = runBlocking {
        stubConfig(template = null, extraConfig = null)

        val success = proxy.send("09121234567", "Your OTP code is 123456")

        assertTrue(success)
        assertEquals(FarazSMSProxy.SIMPLE_PATH, capturedPath.get())

        val body = objectMapper.readTree(capturedBody.get())
        assertEquals("Your OTP code is 123456", body.path("text").asText())
        assertEquals("30001234", body.path("line_number").asText())
        assertEquals("english", body.path("number_format").asText())
        assertEquals("09121234567", body.path("recipients")[0].asText())
    }

    @Test
    fun sendUsesCustomPatternVariableFromExtraConfig(): Unit = runBlocking {
        stubConfig(template = "otp-pattern", extraConfig = "otp")

        val success = proxy.send("9121234567", "654321")

        assertTrue(success)
        val body: JsonNode = objectMapper.readTree(capturedBody.get())
        assertEquals("654321", body.path("attributes").path("otp").asText())
        assertEquals("09121234567", body.path("recipient").asText())
    }

    @Test
    fun sendReturnsFalseWhenProviderReportsErrorStatus(): Unit = runBlocking {
        stubConfig(template = "otp-pattern", extraConfig = null)
        responseBody = """{"status":"error","message":"invalid pattern","data":null}"""

        val success = proxy.send("09121234567", "123456")

        assertFalse(success)
    }

    @Test
    fun sendReturnsFalseWhenHttpCallFails(): Unit = runBlocking {
        stubConfig(template = "otp-pattern", extraConfig = null)
        responseStatus = 401
        responseBody = """{"status":"error","message":"unauthorized"}"""

        val success = proxy.send("09121234567", "123456")

        assertFalse(success)
    }

    @Test
    fun sendThrowsWhenProviderConfigIsMissing() {
        Mockito.`when`(
            runBlocking { repository.findById(SMSProviderType.FARAZSMS.name) }
        ).thenReturn(null)

        assertThrows(Exception::class.java) {
            runBlocking { proxy.send("09121234567", "123456") }
        }
    }

    @Test
    fun normalizeRecipientConvertsInternationalIranianNumbers() {
        assertEquals("09121234567", FarazSMSProxy.normalizeRecipient("+989121234567"))
        assertEquals("09121234567", FarazSMSProxy.normalizeRecipient("989121234567"))
        assertEquals("09121234567", FarazSMSProxy.normalizeRecipient("9121234567"))
        assertEquals("09121234567", FarazSMSProxy.normalizeRecipient("09121234567"))
    }

    private fun stubConfig(template: String?, extraConfig: String?) {
        Mockito.`when`(
            runBlocking { repository.findById(SMSProviderType.FARAZSMS.name) }
        ).thenReturn(
            SMSProviderConfig(
                id = SMSProviderType.FARAZSMS.name,
                enabled = true,
                baseUrl = "http://127.0.0.1:${server.address.port}",
                apiKey = "test-api-key",
                template = template,
                username = null,
                password = null,
                sender = "30001234",
                extraConfig = extraConfig,
            )
        )
    }

    private fun handle(exchange: HttpExchange) {
        capturedPath.set(exchange.requestURI.path)
        capturedApiKey.set(exchange.requestHeaders.getFirst("Api-Key"))
        capturedAccept.set(exchange.requestHeaders.getFirst("Accept"))
        capturedContentType.set(exchange.requestHeaders.getFirst("Content-Type"))
        capturedBody.set(exchange.requestBody.bufferedReader().readText())

        val bytes = responseBody.toByteArray()
        exchange.responseHeaders.add("Content-Type", "application/json")
        exchange.sendResponseHeaders(responseStatus, bytes.size.toLong())
        exchange.responseBody.use { it.write(bytes) }
    }
}
