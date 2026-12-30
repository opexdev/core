package co.nilin.opex.common.config

import org.springframework.boot.SpringApplication
import org.springframework.boot.env.EnvironmentPostProcessor
import org.springframework.core.env.ConfigurableEnvironment
import org.springframework.core.env.MapPropertySource

class SensitiveLoggingDefaults : EnvironmentPostProcessor {
    override fun postProcessEnvironment(environment: ConfigurableEnvironment, application: SpringApplication) {
        environment.propertySources.addLast(MapPropertySource("sensitiveLoggingDefaults", mapOf(
            // The shared error-handler logs raw exception messages and upstream response bodies.
            "logging.level.co.nilin.opex.utility.error.controller.ExceptionController" to "OFF",
            "logging.level.org.springframework.web.reactive.function.client.ExchangeFunctions" to "INFO"
        )))
    }
}
