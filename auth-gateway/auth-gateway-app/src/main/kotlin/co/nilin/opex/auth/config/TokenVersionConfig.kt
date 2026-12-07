package co.nilin.opex.auth.config

import co.nilin.opex.common.security.TokenVersionStore
import org.springframework.beans.factory.annotation.Value
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.data.redis.core.ReactiveStringRedisTemplate
import java.time.Duration

@Configuration
class TokenVersionConfig {

    @Bean
    fun tokenVersionStore(
        redisTemplate: ReactiveStringRedisTemplate,
        // Must be at least the longest access token lifespan of any Keycloak client
        @Value("\${app.auth.token-version-ttl:2d}") ttl: Duration
    ) = TokenVersionStore(redisTemplate, ttl)
}
