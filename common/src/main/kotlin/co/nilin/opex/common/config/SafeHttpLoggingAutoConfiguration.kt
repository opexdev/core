package co.nilin.opex.common.config

import com.fasterxml.jackson.databind.DeserializationFeature
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.databind.node.ArrayNode
import com.fasterxml.jackson.databind.node.ObjectNode
import com.fasterxml.jackson.databind.node.TextNode
import org.springframework.boot.autoconfigure.AutoConfiguration
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean
import org.springframework.context.annotation.Bean
import org.zalando.logbook.BodyFilter
import org.zalando.logbook.HeaderFilter
import org.zalando.logbook.HttpLogFormatter
import org.zalando.logbook.HttpRequest
import org.zalando.logbook.PathFilter
import org.zalando.logbook.QueryFilter
import org.zalando.logbook.core.DefaultHttpLogFormatter
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.function.Predicate

@AutoConfiguration(beforeName = ["org.zalando.logbook.autoconfigure.LogbookAutoConfiguration"])
@ConditionalOnClass(name = ["org.zalando.logbook.Logbook", "org.zalando.logbook.core.DefaultHttpLogFormatter"])
class SafeHttpLoggingAutoConfiguration {
    @Bean("requestCondition")
    @ConditionalOnMissingBean(name = ["requestCondition"])
    fun skipHealthTrafficInLogbook(): Predicate<HttpRequest> =
        Predicate { !HttpTraceFilter.isHealthPath(it.path) }

    @Bean
    fun fullHttpLogFormatter(): HttpLogFormatter = DefaultHttpLogFormatter()

    @Bean
    fun sensitiveHttpHeaders(): HeaderFilter = HeaderFilter { headers ->
        headers.apply { name, values ->
            if (SensitiveHttpLogValues.isSensitive(name)) listOf("***")
            else values.map(SensitiveHttpLogValues::sanitizeLocation)
        }
    }

    @Bean
    fun sensitiveHttpQuery(): QueryFilter = QueryFilter(SensitiveHttpLogValues::sanitizeQuery)

    @Bean
    fun sensitiveHttpPath(): PathFilter = PathFilter(SensitiveHttpLogValues::sanitizePath)

    @Bean
    fun sensitiveHttpBody(): BodyFilter = BodyFilter(SensitiveHttpLogValues::sanitizeBody)
}

private object SensitiveHttpLogValues {
    private const val MASK = "***"
    private val mapper = ObjectMapper()
        .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
        .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)

    private val sensitiveNames = setOf(
        "credentials", "otp", "otpcodes", "totp", "smtppass"
    )
    private val sensitiveSuffixes = listOf(
        "password", "secret", "secretkey", "token", "authorization", "cookie", "apikey",
        "privatekey", "signature", "sessionid", "otpcode", "email", "emailaddress",
        "mobile", "mobilenumber", "phone", "phonenumber"
    )

    private val otpUri = Regex("""(?i)otpauth://[^\s"<>]+""")
    private val smsCredentialPath = Regex("""(?i)/[^/?#]+(?=/verify/lookup\.json(?:$|[?#]))""")
    private val unsafeControl = Regex("""[\p{Cc}\u2028\u2029]""")

    fun isSensitive(name: String): Boolean {
        val normalized = name.lowercase(Locale.ROOT).filter(Char::isLetterOrDigit)
        return normalized in sensitiveNames || sensitiveSuffixes.any(normalized::endsWith)
    }

    fun sanitizeQuery(query: String): String = query.split('&').joinToString("&") { entry ->
        val separator = entry.indexOf('=')
        if (separator < 0) return@joinToString sanitizeEncoded(entry)
        val key = entry.substring(0, separator)
        val name = decode(key)
        val value = entry.substring(separator + 1)
        val sanitized = if (isSensitive(name) || name.equals("code", ignoreCase = true)) MASK
            else sanitizeEncoded(value)
        sanitizeEncoded(key) + "=" + sanitized
    }

    fun sanitizePath(path: String): String =
        smsCredentialPath.replace(path, "/$MASK").split('/').joinToString("/") { sanitizeEncoded(it) }

    fun sanitizeLocation(value: String): String {
        val cleanValue = otpUri.replace(value, MASK)
        val cleanPath = sanitizeText(sanitizePath(cleanValue.substringBefore('?')))
        return if ('?' in cleanValue) cleanPath + "?" + sanitizeQuery(cleanValue.substringAfter('?')) else cleanPath
    }

    fun sanitizeBody(contentType: String?, body: String): String {
        if (body.isBlank()) return body
        val mediaType = contentType?.substringBefore(';')?.trim()?.lowercase(Locale.ROOT)
        return when {
            mediaType == "application/x-www-form-urlencoded" -> sanitizeQuery(body)
            mediaType == "application/json" || mediaType?.endsWith("+json") == true ->
                runCatching { mapper.writeValueAsString(redactJson(mapper.readTree(body))) }.getOrDefault(MASK)
            // Arbitrary text, malformed JSON and uploads can include unnamed credentials or personal data.
            else -> MASK
        }
    }

    private fun redactJson(node: JsonNode): JsonNode = when (node) {
        is ObjectNode -> {
            val sensitiveSetting = sequenceOf("key", "name").any { node[it]?.asText()?.let(::isSensitive) == true }
            val names = node.fieldNames().asSequence().toList()
            for (name in names) {
                val value = node[name]
                val safeName = sanitizeText(name)
                val safeValue = when {
                    isSensitive(name) || (name == "value" && sensitiveSetting) -> TextNode.valueOf(MASK)
                    name == "key" && node.has("accessToken") -> TextNode.valueOf(MASK)
                    name.equals("code", ignoreCase = true) && (!value.isNumber || !node.has("error")) -> TextNode.valueOf(MASK)
                    else -> redactJson(value)
                }
                if (safeName != name) node.remove(name)
                node.set<JsonNode>(safeName, safeValue)
            }
            node
        }
        is ArrayNode -> {
            for (index in 0 until node.size()) node.set(index, redactJson(node[index]))
            node
        }
        is TextNode -> TextNode.valueOf(sanitizeLocation(node.asText()))
        else -> node
    }

    private fun sanitizeEncoded(value: String): String {
        val decoded = decode(value)
        val safeDecoded = sanitizeText(decoded)
        // Keep URL encoding for ordinary data. Replace a value that only reveals sensitive data after decoding.
        return if (decoded != value && decoded != safeDecoded) MASK else sanitizeText(value)
    }

    private fun decode(value: String): String =
        runCatching { URLDecoder.decode(value, StandardCharsets.UTF_8) }.getOrDefault(value)

    private fun sanitizeText(value: String): String =
        unsafeControl.replace(otpUri.replace(value, MASK), " ")
}
