package co.nilin.opex.common.config

import org.springframework.boot.autoconfigure.AutoConfiguration
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass
import org.springframework.context.annotation.Bean
import org.zalando.logbook.Correlation
import org.zalando.logbook.HttpLogFormatter
import org.zalando.logbook.HttpRequest
import org.zalando.logbook.HttpResponse
import org.zalando.logbook.Precorrelation
import org.zalando.logbook.Strategy
import org.zalando.logbook.core.WithoutBodyStrategy

@AutoConfiguration(beforeName = ["org.zalando.logbook.autoconfigure.LogbookAutoConfiguration"])
@ConditionalOnClass(name = ["org.zalando.logbook.Logbook", "org.zalando.logbook.core.WithoutBodyStrategy"])
class SafeHttpLoggingAutoConfiguration {
    @Bean
    fun metadataOnlyLogbookStrategy(): Strategy = WithoutBodyStrategy()

    @Bean
    fun metadataOnlyHttpLogFormatter(): HttpLogFormatter = object : HttpLogFormatter {
        override fun format(precorrelation: Precorrelation, request: HttpRequest): String =
            "HTTP request correlation=${precorrelation.id} origin=${request.origin} method=${request.method}"

        override fun format(correlation: Correlation, response: HttpResponse): String =
            "HTTP response correlation=${correlation.id} origin=${response.origin} " +
                "status=${response.status} durationMs=${correlation.duration.toMillis()}"
    }
}
